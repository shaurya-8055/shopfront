package store

import (
	"context"
	"database/sql"
	"encoding/json"
	"errors"
	"regexp"
	"strconv"
	"strings"
	"time"
	"unicode/utf8"
)

var (
	ErrDeleted          = errors.New("deleted")
	ErrAlreadyExists    = errors.New("already exists")
	ErrDuplicateBarcode = errors.New("duplicate barcode")
)

// ErrValidation names the offending field (empty when the problem is the whole request).
type ErrValidation struct{ Field, Msg string }

func (e ErrValidation) Error() string { return e.Field + ": " + e.Msg }

// Category and Product are the one JSON shape for a row, read from SQL by the fragments below
// and used for both GET responses and the changes feed.
type Category struct {
	ID            string  `json:"id"`
	NameEN        string  `json:"name_en"`
	NameHI        *string `json:"name_hi"`
	SortOrder     int64   `json:"sort_order"`
	DisplayStyle  string  `json:"display_style"`
	IsHidden      bool    `json:"is_hidden"`
	Seq           int64   `json:"seq"`
	Deleted       bool    `json:"deleted"`
	UpdatedAt     string  `json:"updated_at"`
	UpdatedBy     *string `json:"updated_by"`
	UpdatedByName *string `json:"updated_by_name"`
}

type Product struct {
	ID            string  `json:"id"`
	CategoryID    string  `json:"category_id"`
	NameEN        string  `json:"name_en"`
	NameHI        *string `json:"name_hi"`
	SearchAliases *string `json:"search_aliases"`
	PricePaise    int64   `json:"price_paise"`
	Unit          string  `json:"unit"`
	PackSize      *string `json:"pack_size"`
	MrpPaise      *int64  `json:"mrp_paise"`
	Barcode       *string `json:"barcode"`
	StockQty      *int64  `json:"stock_qty"`
	IsFeatured    bool    `json:"is_featured"`
	IsHidden      bool    `json:"is_hidden"`
	Seq           int64   `json:"seq"`
	Deleted       bool    `json:"deleted"`
	UpdatedAt     string  `json:"updated_at"`
	UpdatedBy     *string `json:"updated_by"`
	UpdatedByName *string `json:"updated_by_name"`
}

// Patches: a pointer holds the new value; Set lists the keys present in the request body, so a key
// in Set with a nil pointer is an explicit JSON null (clears a nullable field, 422 on any other).
// ProductPatch deliberately has no price: prices change through PUT /price.
type CategoryPatch struct {
	NameEN       *string         `json:"name_en"`
	NameHI       *string         `json:"name_hi"`
	SortOrder    *int64          `json:"sort_order"`
	DisplayStyle *string         `json:"display_style"`
	IsHidden     *bool           `json:"is_hidden"`
	Set          map[string]bool `json:"-"` // filled by the API from the body's keys
}

type ProductPatch struct {
	CategoryID    *string         `json:"category_id"`
	NameEN        *string         `json:"name_en"`
	NameHI        *string         `json:"name_hi"`
	SearchAliases *string         `json:"search_aliases"`
	Unit          *string         `json:"unit"`
	PackSize      *string         `json:"pack_size"`
	MrpPaise      *int64          `json:"mrp_paise"`
	Barcode       *string         `json:"barcode"`
	StockQty      *int64          `json:"stock_qty"`
	IsFeatured    *bool           `json:"is_featured"`
	IsHidden      *bool           `json:"is_hidden"`
	Set           map[string]bool `json:"-"` // filled by the API from the body's keys
}

// SQL fragments building each row's JSON; the only place a row's shape is defined on the SQL side.
const (
	categoryFrom = ` FROM categories c LEFT JOIN users u ON u.id = c.updated_by`
	categoryJSON = `json_object('id', c.id, 'name_en', c.name_en, 'name_hi', c.name_hi, 'sort_order', c.sort_order,
		'display_style', c.display_style, 'is_hidden', json(iif(c.is_hidden, 'true', 'false')), 'seq', c.seq,
		'deleted', json(iif(c.deleted, 'true', 'false')), 'updated_at', c.updated_at, 'updated_by', c.updated_by,
		'updated_by_name', u.display_name)`
	productFrom = ` FROM products p LEFT JOIN users u ON u.id = p.updated_by`
	productJSON = `json_object('id', p.id, 'category_id', p.category_id, 'name_en', p.name_en, 'name_hi', p.name_hi,
		'search_aliases', p.search_aliases, 'price_paise', p.price_paise, 'unit', p.unit, 'pack_size', p.pack_size,
		'mrp_paise', p.mrp_paise, 'barcode', p.barcode, 'stock_qty', p.stock_qty,
		'is_featured', json(iif(p.is_featured, 'true', 'false')), 'is_hidden', json(iif(p.is_hidden, 'true', 'false')),
		'seq', p.seq, 'deleted', json(iif(p.deleted, 'true', 'false')), 'updated_at', p.updated_at,
		'updated_by', p.updated_by, 'updated_by_name', u.display_name)`
	photoJSON = `json_object('id', h.id, 'product_id', h.product_id, 'position', h.position, 'sha_thumb', h.sha_thumb,
		'sha_medium', h.sha_medium, 'sha_full', h.sha_full, 'width', h.width, 'height', h.height,
		'created_at', h.created_at, 'seq', h.seq, 'deleted', json(iif(h.deleted, 'true', 'false')),
		'updated_at', h.updated_at, 'updated_by', h.updated_by)`
)

type queryer interface {
	QueryRowContext(ctx context.Context, q string, args ...any) *sql.Row
}

func readRow[T any](ctx context.Context, q queryer, query string, id string) (v T, err error) {
	var raw string
	if err = q.QueryRowContext(ctx, query, id).Scan(&raw); errors.Is(err, sql.ErrNoRows) {
		return v, ErrNotFound
	} else if err != nil {
		return v, err
	}
	err = json.Unmarshal([]byte(raw), &v)
	return v, err
}

func readCategory(ctx context.Context, q queryer, id string) (Category, error) {
	return readRow[Category](ctx, q, `SELECT `+categoryJSON+categoryFrom+` WHERE c.id = ?`, id)
}

func readProduct(ctx context.Context, q queryer, id string) (Product, error) {
	return readRow[Product](ctx, q, `SELECT `+productJSON+productFrom+` WHERE p.id = ?`, id)
}

func (s *Store) GetProduct(ctx context.Context, id string) (Product, error) {
	return readProduct(ctx, s.db, id)
}

// write runs fn in one transaction that has taken exactly one seq.
func (s *Store) write(ctx context.Context, fn func(tx *sql.Tx, seq int64, at string) error) error {
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return err
	}
	defer tx.Rollback()
	seq, err := s.nextSeq(tx)
	if err != nil {
		return err
	}
	if err := fn(tx, seq, ts(time.Now())); err != nil {
		return err
	}
	return tx.Commit()
}

var (
	idRE      = regexp.MustCompile(`^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$`)
	barcodeRE = regexp.MustCompile(`^[0-9A-Za-z-]{4,64}$`)
)

const maxPaise = 100_000_000

func verr(field, msg string) error { return ErrValidation{field, msg} }

// trim trims in place and returns the rune count.
func trim(s *string) int { *s = strings.TrimSpace(*s); return utf8.RuneCountInString(*s) }

func trimOpt(s *string) {
	if s != nil {
		trim(s)
	}
}

func validName(n *string, field string) error {
	if l := trim(n); l < 1 || l > 120 {
		return verr(field, "must be 1 to 120 characters")
	}
	return nil
}

func maxLen(s *string, field string, max int) error {
	if s != nil && trim(s) > max {
		return verr(field, "must be at most "+strconv.Itoa(max)+" characters")
	}
	return nil
}

func validateCategory(c *Category) error {
	switch {
	case !idRE.MatchString(c.ID):
		return verr("id", "must be a lowercase UUIDv7")
	case c.DisplayStyle != "TILES" && c.DisplayStyle != "PRICE_LIST":
		return verr("display_style", "must be TILES or PRICE_LIST")
	}
	if err := validName(&c.NameEN, "name_en"); err != nil {
		return err
	}
	return maxLen(c.NameHI, "name_hi", 120)
}

var units = map[string]bool{"PIECE": true, "METRE": true, "SHEET": true, "PACK": true, "DOZEN": true, "KG": true}

func validateProduct(p *Product) error {
	if !idRE.MatchString(p.ID) {
		return verr("id", "must be a lowercase UUIDv7")
	}
	if err := validName(&p.NameEN, "name_en"); err != nil {
		return err
	}
	for _, f := range []struct {
		s     *string
		name  string
		limit int
	}{{p.NameHI, "name_hi", 120}, {p.SearchAliases, "search_aliases", 300}, {p.PackSize, "pack_size", 120}} {
		if err := maxLen(f.s, f.name, f.limit); err != nil {
			return err
		}
	}
	trimOpt(p.Barcode)
	switch {
	case p.PricePaise < 0 || p.PricePaise > maxPaise:
		return verr("price_paise", "must be between 0 and 100000000")
	case p.MrpPaise != nil && (*p.MrpPaise < 0 || *p.MrpPaise > maxPaise):
		return verr("mrp_paise", "must be between 0 and 100000000")
	case p.StockQty != nil && *p.StockQty < 0:
		return verr("stock_qty", "must not be negative")
	case p.Barcode != nil && !barcodeRE.MatchString(*p.Barcode):
		return verr("barcode", "must be 4 to 64 letters, digits or dashes (send null to clear)")
	case !units[p.Unit]:
		return verr("unit", "must be one of PIECE, METRE, SHEET, PACK, DOZEN, KG")
	}
	return nil
}

// setNN applies a non-nullable field: absent leaves dst alone, null is an error.
func setNN[T any](set map[string]bool, key string, v *T, dst *T) error {
	if !set[key] {
		return nil
	}
	if v == nil {
		return verr(key, "cannot be null")
	}
	*dst = *v
	return nil
}

func (p CategoryPatch) apply(c *Category) error {
	if len(p.Set) == 0 {
		return verr("", "nothing to change")
	}
	if p.Set["name_hi"] {
		c.NameHI = p.NameHI
	}
	return errors.Join(setNN(p.Set, "name_en", p.NameEN, &c.NameEN), setNN(p.Set, "sort_order", p.SortOrder, &c.SortOrder),
		setNN(p.Set, "display_style", p.DisplayStyle, &c.DisplayStyle), setNN(p.Set, "is_hidden", p.IsHidden, &c.IsHidden))
}

func (p ProductPatch) apply(c *Product) error {
	if len(p.Set) == 0 {
		return verr("", "nothing to change")
	}
	if p.Set["name_hi"] {
		c.NameHI = p.NameHI
	}
	if p.Set["search_aliases"] {
		c.SearchAliases = p.SearchAliases
	}
	if p.Set["pack_size"] {
		c.PackSize = p.PackSize
	}
	if p.Set["barcode"] {
		c.Barcode = p.Barcode
	}
	if p.Set["mrp_paise"] {
		c.MrpPaise = p.MrpPaise
	}
	if p.Set["stock_qty"] {
		c.StockQty = p.StockQty
	}
	return errors.Join(setNN(p.Set, "category_id", p.CategoryID, &c.CategoryID), setNN(p.Set, "name_en", p.NameEN, &c.NameEN),
		setNN(p.Set, "unit", p.Unit, &c.Unit), setNN(p.Set, "is_featured", p.IsFeatured, &c.IsFeatured),
		setNN(p.Set, "is_hidden", p.IsHidden, &c.IsHidden))
}

func exists(ctx context.Context, tx *sql.Tx, table, id string) (bool, error) {
	var n int
	err := tx.QueryRowContext(ctx, `SELECT count(*) FROM `+table+` WHERE id = ?`, id).Scan(&n)
	return n > 0, err
}

func (s *Store) CreateCategory(ctx context.Context, a Actor, c Category) (out Category, err error) {
	if err = validateCategory(&c); err != nil {
		return
	}
	err = s.write(ctx, func(tx *sql.Tx, seq int64, at string) error {
		if ok, err := exists(ctx, tx, "categories", c.ID); err != nil {
			return err
		} else if ok {
			return ErrAlreadyExists
		}
		if _, err := tx.ExecContext(ctx, `INSERT INTO categories (id, name_en, name_hi, sort_order, display_style, is_hidden, seq, deleted, updated_at, updated_by)
			VALUES (?, ?, ?, ?, ?, ?, ?, 0, ?, ?)`, c.ID, c.NameEN, c.NameHI, c.SortOrder, c.DisplayStyle, c.IsHidden, seq, at, a.ID); err != nil {
			return err
		}
		out, err = readCategory(ctx, tx, c.ID)
		return err
	})
	return
}

func (s *Store) PatchCategory(ctx context.Context, a Actor, id string, p CategoryPatch) (out Category, err error) {
	err = s.write(ctx, func(tx *sql.Tx, seq int64, at string) error {
		c, err := readCategory(ctx, tx, id)
		if err != nil {
			return err
		}
		if err := p.apply(&c); err != nil {
			return err
		}
		if err := validateCategory(&c); err != nil {
			return err
		}
		if _, err := tx.ExecContext(ctx, `UPDATE categories SET name_en = ?, name_hi = ?, sort_order = ?, display_style = ?, is_hidden = ?,
			seq = ?, updated_at = ?, updated_by = ? WHERE id = ?`, c.NameEN, c.NameHI, c.SortOrder, c.DisplayStyle, c.IsHidden, seq, at, a.ID, id); err != nil {
			return err
		}
		out, err = readCategory(ctx, tx, id)
		return err
	})
	return
}

// checkProductRefs verifies the live category and that no other live product has the barcode.
func checkProductRefs(ctx context.Context, tx *sql.Tx, p *Product) error {
	var deleted bool
	switch err := tx.QueryRowContext(ctx, `SELECT deleted FROM categories WHERE id = ?`, p.CategoryID).Scan(&deleted); {
	case errors.Is(err, sql.ErrNoRows):
		return verr("category_id", "category does not exist")
	case err != nil:
		return err
	case deleted:
		return verr("category_id", "category is deleted")
	}
	if p.Barcode == nil {
		return nil
	}
	var n int
	if err := tx.QueryRowContext(ctx, `SELECT count(*) FROM products WHERE barcode = ? AND deleted = 0 AND id <> ?`, *p.Barcode, p.ID).Scan(&n); err != nil {
		return err
	}
	if n > 0 {
		return ErrDuplicateBarcode
	}
	return nil
}

func (s *Store) CreateProduct(ctx context.Context, a Actor, p Product) (out Product, err error) {
	if err = validateProduct(&p); err != nil {
		return
	}
	err = s.write(ctx, func(tx *sql.Tx, seq int64, at string) error {
		if ok, err := exists(ctx, tx, "products", p.ID); err != nil {
			return err
		} else if ok {
			return ErrAlreadyExists
		}
		if err := checkProductRefs(ctx, tx, &p); err != nil {
			return err
		}
		if _, err := tx.ExecContext(ctx, `INSERT INTO products (id, category_id, name_en, name_hi, search_aliases, price_paise, unit, pack_size,
			mrp_paise, barcode, stock_qty, is_featured, is_hidden, seq, deleted, updated_at, updated_by)
			VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?)`,
			p.ID, p.CategoryID, p.NameEN, p.NameHI, p.SearchAliases, p.PricePaise, p.Unit, p.PackSize,
			p.MrpPaise, p.Barcode, p.StockQty, p.IsFeatured, p.IsHidden, seq, at, a.ID); err != nil {
			return err
		}
		if _, err := tx.ExecContext(ctx, `INSERT INTO price_changes (product_id, old_paise, new_paise, changed_by, changed_at) VALUES (?, NULL, ?, ?, ?)`,
			p.ID, p.PricePaise, a.ID, at); err != nil {
			return err
		}
		out, err = readProduct(ctx, tx, p.ID)
		return err
	})
	return
}

func (s *Store) PatchProduct(ctx context.Context, a Actor, id string, p ProductPatch) (out Product, err error) {
	err = s.write(ctx, func(tx *sql.Tx, seq int64, at string) error {
		cur, err := readProduct(ctx, tx, id)
		if err != nil {
			return err
		}
		if cur.Deleted {
			return ErrDeleted
		}
		if err := p.apply(&cur); err != nil {
			return err
		}
		if err := validateProduct(&cur); err != nil {
			return err
		}
		if err := checkProductRefs(ctx, tx, &cur); err != nil {
			return err
		}
		if _, err := tx.ExecContext(ctx, `UPDATE products SET category_id = ?, name_en = ?, name_hi = ?, search_aliases = ?, unit = ?, pack_size = ?,
			mrp_paise = ?, barcode = ?, stock_qty = ?, is_featured = ?, is_hidden = ?, seq = ?, updated_at = ?, updated_by = ? WHERE id = ?`,
			cur.CategoryID, cur.NameEN, cur.NameHI, cur.SearchAliases, cur.Unit, cur.PackSize,
			cur.MrpPaise, cur.Barcode, cur.StockQty, cur.IsFeatured, cur.IsHidden, seq, at, a.ID, id); err != nil {
			return err
		}
		out, err = readProduct(ctx, tx, id)
		return err
	})
	return
}

func (s *Store) DeleteProduct(ctx context.Context, a Actor, id string) error {
	return s.write(ctx, func(tx *sql.Tx, seq int64, at string) error {
		cur, err := readProduct(ctx, tx, id)
		if err != nil {
			return err
		}
		if cur.Deleted {
			return ErrDeleted
		}
		_, err = tx.ExecContext(ctx, `UPDATE products SET deleted = 1, seq = ?, updated_at = ?, updated_by = ? WHERE id = ?`, seq, at, a.ID, id)
		return err
	})
}
