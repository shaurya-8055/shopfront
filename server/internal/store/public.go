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
}

type PublicCategory struct {
	ID, NameEN   string
	NameHI       *string
	DisplayStyle string // "TILES" | "PRICE_LIST"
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

	where, args := `p.deleted = 0 AND p.is_hidden = 0`, []any{}
	if q.CategoryID != "" {
		where += ` AND p.category_id = ?`
		args = append(args, q.CategoryID)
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
	page := max(q.Page, 1)
	args = append(args, PublicPageSize+1, (page-1)*PublicPageSize)
	rows, err := s.db.QueryContext(ctx, `SELECT p.id, p.category_id, p.name_en, p.name_hi, p.price_paise, p.unit, p.pack_size, p.mrp_paise,
		p.is_featured, c.display_style,
		h.sha_thumb, h.sha_medium
		FROM products p JOIN categories c ON c.id = p.category_id AND c.deleted = 0 AND c.is_hidden = 0
		LEFT JOIN photos h ON h.id = (SELECT id FROM photos WHERE product_id = p.id AND deleted = 0 ORDER BY position, created_at, id LIMIT 1)
		WHERE `+where+` ORDER BY p.is_featured DESC, c.sort_order, p.name_en, p.id LIMIT ? OFFSET ?`, args...)
	if err != nil {
		return pg, err
	}
	defer rows.Close()
	for rows.Next() {
		var p PublicProduct
		if err := rows.Scan(&p.ID, &p.CategoryID, &p.NameEN, &p.NameHI, &p.PricePaise, &p.Unit, &p.PackSize, &p.MrpPaise,
			&p.IsFeatured, &p.DisplayStyle, &p.ShaThumb, &p.ShaMedium); err != nil {
			return pg, err
		}
		pg.Products = append(pg.Products, p)
	}
	if err := rows.Err(); err != nil {
		return pg, err
	}
	if len(pg.Products) > PublicPageSize {
		pg.HasMore, pg.Products = true, pg.Products[:PublicPageSize]
	}
	return pg, nil
}
