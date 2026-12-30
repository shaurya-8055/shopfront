package store

import (
	"context"
	"strings"
)

const PublicPageSize = 60

type PublicQuery struct {
	CategoryID string // "" = all visible categories
	Search     string // raw user text; "" = no filter
	Page       int    // 1-based; values < 1 are treated as 1
	Filter     string // "" | "offer" | "u10" | "10to50" | "o50"; anything else = none
	Sort       string // "" | "price_asc" | "price_desc"; anything else = default
	ProductID  string // "" = no filter; set = only that visible product
	NoProducts bool   // categories and counts only: Products, Matching and HasMore stay empty
}

type PublicCategory struct {
	ID, NameEN   string
	NameHI       *string
	DisplayStyle string // "TILES" | "PRICE_LIST"
	Count        int    // visible products in it
}

type PublicProduct struct {
	ID, CategoryID, NameEN string
	NameHI                 *string
	PricePaise             int64
	Unit                   string
	PackSize               *string
	MrpPaise               *int64
	IsFeatured             bool
	DisplayStyle           string  // its category's
	ShaThumb, ShaMedium    *string // first live photo by position; nil when none
}

type PublicPage struct {
	Categories []PublicCategory // all visible, for the tabs
	Products   []PublicProduct  // this page, at most PublicPageSize
	HasMore    bool
	Total      int // visible products in the category scope, ignoring Search, Filter and page
	Matching   int // products matching category, Search and Filter, ignoring page
}

var publicFilters = map[string]string{
	"offer":  `p.price_paise > 0 AND p.mrp_paise IS NOT NULL AND p.mrp_paise > p.price_paise`,
	"u10":    `p.price_paise > 0 AND p.price_paise < 1000`,
	"10to50": `p.price_paise BETWEEN 1000 AND 5000`,
	"o50":    `p.price_paise > 5000`,
}

var publicSorts = map[string]string{
	"price_asc":  `(p.price_paise = 0), p.price_paise, p.name_en, p.id`,
	"price_desc": `(p.price_paise = 0), p.price_paise DESC, p.name_en, p.id`,
}

const publicDefaultOrder = `p.is_featured DESC, c.sort_order, p.name_en, p.id`

// publicProducts runs the shared product SELECT; where and order are fixed fragments, user values are in args.
func (s *Store) publicProducts(ctx context.Context, where, order string, args []any) ([]PublicProduct, error) {
	rows, err := s.db.QueryContext(ctx, `SELECT p.id, p.category_id, p.name_en, p.name_hi, p.price_paise, p.unit, p.pack_size, p.mrp_paise,
		p.is_featured, c.display_style,
		h.sha_thumb, h.sha_medium
		FROM products p JOIN categories c ON c.id = p.category_id AND c.deleted = 0 AND c.is_hidden = 0
		LEFT JOIN photos h ON h.id = (SELECT id FROM photos WHERE product_id = p.id AND deleted = 0 ORDER BY position, created_at, id LIMIT 1)
		WHERE `+where+` ORDER BY `+order+` LIMIT ? OFFSET ?`, args...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []PublicProduct
	for rows.Next() {
		var p PublicProduct
		if err := rows.Scan(&p.ID, &p.CategoryID, &p.NameEN, &p.NameHI, &p.PricePaise, &p.Unit, &p.PackSize, &p.MrpPaise,
			&p.IsFeatured, &p.DisplayStyle, &p.ShaThumb, &p.ShaMedium); err != nil {
			return nil, err
		}
		out = append(out, p)
	}
	return out, rows.Err()
}

// PublicFeatured returns visible featured products in default order, at most limit.
func (s *Store) PublicFeatured(ctx context.Context, limit int) ([]PublicProduct, error) {
	return s.publicProducts(ctx, `p.deleted = 0 AND p.is_hidden = 0 AND p.is_featured = 1`, publicDefaultOrder, []any{limit, 0})
}

// PublicShelves returns up to perCat visible products per visible category, by category ID, each in default order.
func (s *Store) PublicShelves(ctx context.Context, perCat int) (map[string][]PublicProduct, error) {
	all, err := s.publicProducts(ctx, `p.id IN (SELECT id FROM (SELECT p.id,
		ROW_NUMBER() OVER (PARTITION BY p.category_id ORDER BY `+publicDefaultOrder+`) AS n
		FROM products p JOIN categories c ON c.id = p.category_id AND c.deleted = 0 AND c.is_hidden = 0
		WHERE p.deleted = 0 AND p.is_hidden = 0) WHERE n <= ?)`, publicDefaultOrder, []any{perCat, -1, 0})
	if err != nil {
		return nil, err
	}
	out := map[string][]PublicProduct{}
	for _, p := range all {
		out[p.CategoryID] = append(out[p.CategoryID], p)
	}
	return out, nil
}

// PublicBrandCounts counts visible products whose name, Hindi name or search words contain each brand, case-insensitively.
func (s *Store) PublicBrandCounts(ctx context.Context, brands []string) (map[string]int, error) {
	out := map[string]int{}
	if len(brands) == 0 {
		return out, nil
	}
	var args []any
	for _, b := range brands {
		args = append(args, b, "%"+likeEscaper.Replace(strings.ToLower(b))+"%")
	}
	rows, err := s.db.QueryContext(ctx, `WITH b(name, pat) AS (VALUES `+strings.TrimSuffix(strings.Repeat("(?, ?),", len(brands)), ",")+`)
		SELECT b.name, count(*) FROM b JOIN products p ON lower(p.name_en) LIKE b.pat ESCAPE '\'
			OR lower(coalesce(p.name_hi,'')) LIKE b.pat ESCAPE '\' OR lower(coalesce(p.search_aliases,'')) LIKE b.pat ESCAPE '\'
		JOIN categories c ON c.id = p.category_id AND c.deleted = 0 AND c.is_hidden = 0
		WHERE p.deleted = 0 AND p.is_hidden = 0 GROUP BY b.name`, args...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	for rows.Next() {
		var name string
		var n int
		if err := rows.Scan(&name, &n); err != nil {
			return nil, err
		}
		out[name] = n
	}
	return out, rows.Err()
}

var likeEscaper = strings.NewReplacer(`\`, `\\`, `%`, `\%`, `_`, `\_`)

// PublicCatalog reads the visible catalogue for the public page. It selects only public columns.
// ponytail: LIKE scan; add FTS past ~10k products
func (s *Store) PublicCatalog(ctx context.Context, q PublicQuery) (PublicPage, error) {
	var pg PublicPage
	crows, err := s.db.QueryContext(ctx, `SELECT id, name_en, name_hi, display_style FROM categories
		WHERE deleted = 0 AND is_hidden = 0 ORDER BY sort_order, name_en`)
	if err != nil {
		return pg, err
	}
	defer crows.Close()
	for crows.Next() {
		var c PublicCategory
		if err := crows.Scan(&c.ID, &c.NameEN, &c.NameHI, &c.DisplayStyle); err != nil {
			return pg, err
		}
		pg.Categories = append(pg.Categories, c)
	}
	if err := crows.Err(); err != nil {
		return pg, err
	}

	counts := map[string]int{}
	nrows, err := s.db.QueryContext(ctx, `SELECT p.category_id, count(*) FROM products p
		JOIN categories c ON c.id = p.category_id AND c.deleted = 0 AND c.is_hidden = 0
		WHERE p.deleted = 0 AND p.is_hidden = 0 GROUP BY p.category_id`)
	if err != nil {
		return pg, err
	}
	defer nrows.Close()
	for nrows.Next() {
		var id string
		var n int
		if err := nrows.Scan(&id, &n); err != nil {
			return pg, err
		}
		counts[id] = n
		if q.CategoryID == "" {
			pg.Total += n
		}
	}
	if err := nrows.Err(); err != nil {
		return pg, err
	}
	if q.CategoryID != "" {
		pg.Total = counts[q.CategoryID]
	}
	for i := range pg.Categories {
		pg.Categories[i].Count = counts[pg.Categories[i].ID]
	}
	if q.NoProducts {
		return pg, nil
	}

	where, args := `p.deleted = 0 AND p.is_hidden = 0`, []any{}
	if q.CategoryID != "" {
		where += ` AND p.category_id = ?`
		args = append(args, q.CategoryID)
	}
	if q.ProductID != "" {
		where += ` AND p.id = ?`
		args = append(args, q.ProductID)
	}
	words := strings.Fields(q.Search)
	if len(words) > 8 { // SQLite caps bound variables; 8 words is plenty
		words = words[:8]
	}
	for _, w := range words {
		like := "%" + likeEscaper.Replace(strings.ToLower(w)) + "%"
		where += ` AND (lower(p.name_en) LIKE ? ESCAPE '\' OR lower(coalesce(p.name_hi,'')) LIKE ? ESCAPE '\' OR lower(coalesce(p.search_aliases,'')) LIKE ? ESCAPE '\')`
		args = append(args, like, like, like)
	}
	if f, ok := publicFilters[q.Filter]; ok {
		where += ` AND (` + f + `)`
	}
	if err := s.db.QueryRowContext(ctx, `SELECT count(*) FROM products p
		JOIN categories c ON c.id = p.category_id AND c.deleted = 0 AND c.is_hidden = 0 WHERE `+where, args...).Scan(&pg.Matching); err != nil {
		return pg, err
	}
	order, ok := publicSorts[q.Sort]
	if !ok {
		order = publicDefaultOrder
	}
	page := max(q.Page, 1)
	args = append(args, PublicPageSize+1, (page-1)*PublicPageSize)
	if pg.Products, err = s.publicProducts(ctx, where, order, args); err != nil {
		return pg, err
	}
	if len(pg.Products) > PublicPageSize {
		pg.HasMore, pg.Products = true, pg.Products[:PublicPageSize]
	}
	return pg, nil
}
