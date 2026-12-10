package store

import (
	"context"
	"database/sql"
	"errors"
	"time"
)

// PriceConflict is returned by SetPrice when the caller's base price is stale.
type PriceConflict struct {
	CurrentPaise int64
	ChangedBy    string // display name of whoever set the current price
	ChangedAt    time.Time
}

func (*PriceConflict) Error() string { return "price changed since the base price was read" }

type PriceChange struct {
	ID            int64   `json:"id"`
	ProductID     string  `json:"product_id"`
	OldPaise      *int64  `json:"old_paise"`
	NewPaise      int64   `json:"new_paise"`
	ChangedBy     string  `json:"changed_by"`
	ChangedByName *string `json:"changed_by_name"`
	ChangedAt     string  `json:"changed_at"`
	BulkID        *string `json:"bulk_id"`
}

var errNoChange = errors.New("no change") // rolls the transaction back so no seq is spent

// SetPrice is a compare-and-set on the price, all inside one write transaction.
// new == current succeeds untouched (the wanted state already holds); base != current is a *PriceConflict.
func (s *Store) SetPrice(ctx context.Context, a Actor, id string, newPaise, basePaise int64) (out Product, err error) {
	if newPaise < 0 || newPaise > maxPaise {
		return out, verr("price_paise", "must be between 0 and 100000000")
	}
	if basePaise < 0 || basePaise > maxPaise {
		return out, verr("base_price_paise", "must be between 0 and 100000000")
	}
	err = s.write(ctx, func(tx *sql.Tx, seq int64, at string) error {
		cur, err := readProduct(ctx, tx, id)
		if err != nil {
			return err
		}
		if cur.Deleted {
			return ErrDeleted
		}
		if newPaise == cur.PricePaise {
			out = cur
			return errNoChange
		}
		if basePaise != cur.PricePaise {
			c := &PriceConflict{CurrentPaise: cur.PricePaise}
			var name, when sql.NullString
			switch err := tx.QueryRowContext(ctx, `SELECT u.display_name, pc.changed_at FROM price_changes pc LEFT JOIN users u ON u.id = pc.changed_by
				WHERE pc.product_id = ? ORDER BY pc.id DESC LIMIT 1`, id).Scan(&name, &when); {
			case errors.Is(err, sql.ErrNoRows): // no history: fall back to the product's own stamp
				when.String = cur.UpdatedAt
				if cur.UpdatedByName != nil {
					name.String = *cur.UpdatedByName
				}
			case err != nil:
				return err
			}
			c.ChangedBy = name.String
			if c.ChangedAt, err = time.Parse(time.RFC3339Nano, when.String); err != nil {
				return err
			}
			return c
		}
		if _, err := tx.ExecContext(ctx, `UPDATE products SET price_paise = ?, seq = ?, updated_at = ?, updated_by = ? WHERE id = ?`,
			newPaise, seq, at, a.ID, id); err != nil {
			return err
		}
		if _, err := tx.ExecContext(ctx, `INSERT INTO price_changes (product_id, old_paise, new_paise, changed_by, changed_at) VALUES (?, ?, ?, ?, ?)`,
			id, cur.PricePaise, newPaise, a.ID, at); err != nil {
			return err
		}
		out, err = readProduct(ctx, tx, id)
		return err
	})
	if errors.Is(err, errNoChange) {
		err = nil
	}
	return
}

// PriceHistory lists a product's price changes, newest first. Deleted products keep their history.
func (s *Store) PriceHistory(ctx context.Context, id string) ([]PriceChange, error) {
	if _, err := s.GetProduct(ctx, id); err != nil {
		return nil, err
	}
	rows, err := s.db.QueryContext(ctx, `SELECT pc.id, pc.product_id, pc.old_paise, pc.new_paise, pc.changed_by, u.display_name, pc.changed_at, pc.bulk_id
		FROM price_changes pc LEFT JOIN users u ON u.id = pc.changed_by WHERE pc.product_id = ? ORDER BY pc.id DESC`, id)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []PriceChange{}
	for rows.Next() {
		var c PriceChange
		if err := rows.Scan(&c.ID, &c.ProductID, &c.OldPaise, &c.NewPaise, &c.ChangedBy, &c.ChangedByName, &c.ChangedAt, &c.BulkID); err != nil {
			return nil, err
		}
		out = append(out, c)
	}
	return out, rows.Err()
}
