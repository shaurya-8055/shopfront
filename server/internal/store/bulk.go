package store

import (
	"context"
	"database/sql"
	"errors"
	"time"
)

var (
	ErrAlreadyUndone = errors.New("already undone")
	ErrUndoExpired   = errors.New("undo window passed")
)

const undoWindow = 24 * time.Hour

type BulkRequest struct {
	CategoryID string
	Mode       string // "ADD_RUPEES" | "ADD_PERCENT"
	Amount     int64  // whole rupees for ADD_RUPEES, whole percent for ADD_PERCENT; may be negative
	RoundTo    int64  // paise: 100, 500 or 1000
}

type BulkLine struct {
	ProductID string `json:"product_id"`
	Name      string `json:"name"`
	OldPaise  int64  `json:"old_paise"`
	NewPaise  int64  `json:"new_paise"`
}

type KeptLine struct {
	ProductID string `json:"product_id"`
	Name      string `json:"name"`
	ChangedBy string `json:"changed_by"`
}

type BulkUndoResult struct {
	Reverted int        `json:"reverted"`
	Kept     []KeptLine `json:"kept"`
}

// NewPrice is the price after the change, in integer paise. Maths runs in hundredths of a paise so a
// percentage is exact; then it rounds up to RoundTo for a rise, down for a fall, and never goes below 0.
func NewPrice(old int64, r BulkRequest) int64 {
	n := old * 100 // hundredths of a paise
	if r.Mode == "ADD_RUPEES" {
		n += r.Amount * 10000
	} else {
		n += old * r.Amount
	}
	unit := r.RoundTo * 100
	switch {
	case n == old*100:
		return old
	case n <= 0:
		return 0
	case n > old*100:
		n = (n + unit - 1) / unit * unit
	default:
		n = n / unit * unit
	}
	return n / 100
}

func (r BulkRequest) validate() error {
	switch {
	case r.Mode == "ADD_RUPEES" && (r.Amount < -1_000_000 || r.Amount > 1_000_000):
		return verr("amount", "must be between -1000000 and 1000000 rupees")
	case r.Mode == "ADD_PERCENT" && (r.Amount < -100 || r.Amount > 1000):
		return verr("amount", "must be between -100 and 1000 percent")
	case r.Mode != "ADD_RUPEES" && r.Mode != "ADD_PERCENT":
		return verr("mode", "must be ADD_RUPEES or ADD_PERCENT")
	case r.RoundTo != 100 && r.RoundTo != 500 && r.RoundTo != 1000:
		return verr("round_to", "must be 100, 500 or 1000")
	}
	return nil
}

type querier interface {
	QueryContext(ctx context.Context, q string, args ...any) (*sql.Rows, error)
	QueryRowContext(ctx context.Context, q string, args ...any) *sql.Row
}

// bulkLines lists every live product in the category whose price would change.
func bulkLines(ctx context.Context, q querier, r BulkRequest) ([]BulkLine, error) {
	if err := r.validate(); err != nil {
		return nil, err
	}
	var deleted bool
	if err := q.QueryRowContext(ctx, `SELECT deleted FROM categories WHERE id = ?`, r.CategoryID).Scan(&deleted); errors.Is(err, sql.ErrNoRows) {
		return nil, ErrNotFound
	} else if err != nil {
		return nil, err
	} else if deleted {
		return nil, ErrDeleted
	}
	rows, err := q.QueryContext(ctx, `SELECT id, name_en, price_paise FROM products WHERE category_id = ? AND NOT deleted ORDER BY name_en, id`, r.CategoryID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []BulkLine{}
	for rows.Next() {
		var l BulkLine
		if err := rows.Scan(&l.ProductID, &l.Name, &l.OldPaise); err != nil {
			return nil, err
		}
		if l.NewPaise = NewPrice(l.OldPaise, r); l.NewPaise == l.OldPaise {
			continue
		}
		if l.NewPaise > maxPaise {
			return nil, verr("amount", "a new price would go above ₹10,00,000")
		}
		out = append(out, l)
	}
	return out, rows.Err()
}

func (s *Store) BulkPreview(ctx context.Context, r BulkRequest) ([]BulkLine, error) {
	return bulkLines(ctx, s.db, r)
}

// BulkApply recomputes from current prices and writes every change in one transaction, one seq per product.
func (s *Store) BulkApply(ctx context.Context, a Actor, r BulkRequest) (bulkID string, changed int, err error) {
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return "", 0, err
	}
	defer tx.Rollback()
	lines, err := bulkLines(ctx, tx, r)
	if err != nil {
		return "", 0, err
	}
	if len(lines) == 0 {
		return "", 0, verr("amount", "no prices would change")
	}
	bulkID, at := newID(), ts(time.Now())
	if _, err := tx.ExecContext(ctx, `INSERT INTO bulks (id, category_id, created_by, created_at) VALUES (?, ?, ?, ?)`, bulkID, r.CategoryID, a.ID, at); err != nil {
		return "", 0, err
	}
	for _, l := range lines {
		if err := s.setBulkPrice(ctx, tx, a, l.ProductID, l.OldPaise, l.NewPaise, &bulkID, at); err != nil {
			return "", 0, err
		}
	}
	return bulkID, len(lines), tx.Commit()
}

// setBulkPrice takes its own seq, so every changed product gets one (the /changes paging invariant).
func (s *Store) setBulkPrice(ctx context.Context, tx *sql.Tx, a Actor, id string, oldP, newP int64, bulkID *string, at string) error {
	seq, err := s.nextSeq(tx)
	if err != nil {
		return err
	}
	if _, err := tx.ExecContext(ctx, `UPDATE products SET price_paise = ?, seq = ?, updated_at = ?, updated_by = ? WHERE id = ?`, newP, seq, at, a.ID, id); err != nil {
		return err
	}
	_, err = tx.ExecContext(ctx, `INSERT INTO price_changes (product_id, old_paise, new_paise, changed_by, changed_at, bulk_id) VALUES (?, ?, ?, ?, ?, ?)`,
		id, oldP, newP, a.ID, at, bulkID)
	return err
}

type undoItem struct {
	ProductID, Name, ChangedBy string
	CurrentPaise, OldPaise     int64
	Keep                       bool
}

// undoPlan decides, per product of the bulk, revert or keep; deleted products are left out.
// Undo and undo-preview both run it, so the preview can never disagree with the undo.
func undoPlan(ctx context.Context, q querier, bulkID string, now time.Time) ([]undoItem, error) {
	var created string
	var undone sql.NullString
	if err := q.QueryRowContext(ctx, `SELECT created_at, undone_at FROM bulks WHERE id = ?`, bulkID).Scan(&created, &undone); errors.Is(err, sql.ErrNoRows) {
		return nil, ErrNotFound
	} else if err != nil {
		return nil, err
	}
	if undone.Valid {
		return nil, ErrAlreadyUndone
	}
	at, err := time.Parse(time.RFC3339Nano, created)
	if err != nil {
		return nil, err
	}
	if now.Sub(at) > undoWindow {
		return nil, ErrUndoExpired
	}
	rows, err := q.QueryContext(ctx, `SELECT pc.product_id, p.name_en, pc.old_paise, pc.new_paise, l.id > pc.id, u.display_name
		FROM price_changes pc
		JOIN products p ON p.id = pc.product_id AND NOT p.deleted
		JOIN price_changes l ON l.id = (SELECT max(id) FROM price_changes WHERE product_id = pc.product_id)
		LEFT JOIN users u ON u.id = l.changed_by
		WHERE pc.bulk_id = ? ORDER BY p.name_en, pc.id`, bulkID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []undoItem
	for rows.Next() {
		var it undoItem
		var by sql.NullString
		if err := rows.Scan(&it.ProductID, &it.Name, &it.OldPaise, &it.CurrentPaise, &it.Keep, &by); err != nil {
			return nil, err
		}
		it.ChangedBy = by.String
		out = append(out, it)
	}
	return out, rows.Err()
}

func undoResult(plan []undoItem) BulkUndoResult {
	res := BulkUndoResult{Kept: []KeptLine{}}
	for _, it := range plan {
		if it.Keep {
			res.Kept = append(res.Kept, KeptLine{it.ProductID, it.Name, it.ChangedBy})
		} else {
			res.Reverted++
		}
	}
	return res
}

// BulkUndoPreview is what BulkUndo would do, with nothing written.
func (s *Store) BulkUndoPreview(ctx context.Context, bulkID string, now time.Time) (BulkUndoResult, error) {
	plan, err := undoPlan(ctx, s.db, bulkID, now)
	return undoResult(plan), err
}

// BulkUndo reverts every product not changed since, in one transaction, then marks the bulk undone.
func (s *Store) BulkUndo(ctx context.Context, a Actor, bulkID string, now time.Time) (BulkUndoResult, error) {
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return BulkUndoResult{}, err
	}
	defer tx.Rollback()
	plan, err := undoPlan(ctx, tx, bulkID, now)
	if err != nil {
		return BulkUndoResult{}, err
	}
	at := ts(time.Now())
	for _, it := range plan {
		if !it.Keep {
			if err := s.setBulkPrice(ctx, tx, a, it.ProductID, it.CurrentPaise, it.OldPaise, nil, at); err != nil {
				return BulkUndoResult{}, err
			}
		}
	}
	if _, err := tx.ExecContext(ctx, `UPDATE bulks SET undone_at = ? WHERE id = ?`, ts(now), bulkID); err != nil {
		return BulkUndoResult{}, err
	}
	return undoResult(plan), tx.Commit()
}
