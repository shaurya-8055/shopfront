package store

import (
	"context"
	"database/sql"
	"errors"
	"slices"
	"time"
)

// Banner is a poster in the website carousel. Banners are website-only: they are not in the changes feed.
type Banner struct {
	ID        string  `json:"id"`
	Sha       string  `json:"sha"`
	Title     string  `json:"title"`
	LinkKind  string  `json:"link_kind"` // "NONE" | "CATEGORY" | "PRODUCT"
	LinkID    *string `json:"link_id"`   // nil iff NONE
	Position  int     `json:"position"`
	Active    bool    `json:"active"`
	LinkLabel *string `json:"link_label"` // category/product name_en; nil if NONE or target gone
	CreatedAt string  `json:"created_at"`
	UpdatedAt string  `json:"updated_at"`
}

// BannerPatch changes the non-nil fields; ClearLink removes the link and wins over LinkKind/LinkID.
type BannerPatch struct {
	Title, LinkKind, LinkID *string
	ClearLink               bool
	Active                  *bool
	Position                *int
}

// PublicBanner is what the website renders.
type PublicBanner struct {
	Sha, Title, Href string  // Href "" = no link; "?c=<id>" or "?p=<id>"
	Name             string  // the link target's name_en; "" without a link
	NameHI           *string // and its name_hi
}

var (
	ErrTooManyBanners = errors.New("too many active banners")
	ErrBadLink        = errors.New("link target not found")
)

const maxActiveBanners = 10

const bannerSelect = `SELECT b.id, b.sha, b.title, b.link_kind, b.link_id, b.position, b.active,
	coalesce(c.name_en, p.name_en), b.created_at, b.updated_at
	FROM banners b
	LEFT JOIN categories c ON b.link_kind = 'CATEGORY' AND c.id = b.link_id AND c.deleted = 0
	LEFT JOIN products p ON b.link_kind = 'PRODUCT' AND p.id = b.link_id AND p.deleted = 0`

const bannerOrder = ` ORDER BY position, created_at, id`

func scanBanner(r interface{ Scan(...any) error }) (Banner, error) {
	var b Banner
	err := r.Scan(&b.ID, &b.Sha, &b.Title, &b.LinkKind, &b.LinkID, &b.Position, &b.Active, &b.LinkLabel, &b.CreatedAt, &b.UpdatedAt)
	if errors.Is(err, sql.ErrNoRows) {
		err = ErrNotFound
	}
	return b, err
}

func readBanner(ctx context.Context, q queryer, id string) (Banner, error) {
	return scanBanner(q.QueryRowContext(ctx, bannerSelect+` WHERE b.id = ?`, id))
}

// ListBanners returns every banner, inactive ones included, by position.
func (s *Store) ListBanners(ctx context.Context) ([]Banner, error) {
	rows, err := s.db.QueryContext(ctx, bannerSelect+` ORDER BY b.position, b.created_at, b.id`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []Banner{}
	for rows.Next() {
		b, err := scanBanner(rows)
		if err != nil {
			return nil, err
		}
		out = append(out, b)
	}
	return out, rows.Err()
}

// bannerTx is like write but takes no seq: banners are not in the changes feed.
func (s *Store) bannerTx(ctx context.Context, fn func(tx *sql.Tx, at string) error) error {
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return err
	}
	defer tx.Rollback()
	if err := fn(tx, ts(time.Now())); err != nil {
		return err
	}
	return tx.Commit()
}

// checkBannerLink validates the kind/id pair and that the target is not deleted.
func checkBannerLink(ctx context.Context, tx *sql.Tx, kind string, id *string) error {
	var table string
	switch kind {
	case "NONE":
		if id != nil {
			return verr("link_id", "must be empty when link_kind is NONE")
		}
		return nil
	case "CATEGORY":
		table = "categories"
	case "PRODUCT":
		table = "products"
	default:
		return verr("link_kind", "must be NONE, CATEGORY or PRODUCT")
	}
	if id == nil {
		return verr("link_id", "is required")
	}
	var n int
	if err := tx.QueryRowContext(ctx, `SELECT count(*) FROM `+table+` WHERE id = ? AND deleted = 0`, *id).Scan(&n); err != nil {
		return err
	}
	if n == 0 {
		return ErrBadLink
	}
	return nil
}

func checkBannerRoom(ctx context.Context, tx *sql.Tx) error {
	var n int
	if err := tx.QueryRowContext(ctx, `SELECT count(*) FROM banners WHERE active = 1`).Scan(&n); err != nil {
		return err
	}
	if n >= maxActiveBanners {
		return ErrTooManyBanners
	}
	return nil
}

func bannerIDs(ctx context.Context, tx *sql.Tx) ([]string, error) {
	rows, err := tx.QueryContext(ctx, `SELECT id FROM banners`+bannerOrder)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var ids []string
	for rows.Next() {
		var id string
		if err := rows.Scan(&id); err != nil {
			return nil, err
		}
		ids = append(ids, id)
	}
	return ids, rows.Err()
}

// numberBanners stores positions 0..n-1 in the order of ids.
func numberBanners(ctx context.Context, tx *sql.Tx, ids []string) error {
	for i, id := range ids {
		if _, err := tx.ExecContext(ctx, `UPDATE banners SET position = ? WHERE id = ?`, i, id); err != nil {
			return err
		}
	}
	return nil
}

// CreateBanner appends an active banner. The caller has checked that sha is in the media dir.
func (s *Store) CreateBanner(ctx context.Context, a Actor, sha, title, kind string, linkID *string) (out Banner, err error) {
	if err = maxLen(&title, "title", 80); err != nil {
		return
	}
	err = s.bannerTx(ctx, func(tx *sql.Tx, at string) error {
		if err := checkBannerLink(ctx, tx, kind, linkID); err != nil {
			return err
		}
		if err := checkBannerRoom(ctx, tx); err != nil {
			return err
		}
		id := newID()
		// positions are contiguous, so the count is the next one
		if _, err := tx.ExecContext(ctx, `INSERT INTO banners (id, sha, title, link_kind, link_id, position, active, created_by, created_at, updated_at)
			VALUES (?, ?, ?, ?, ?, (SELECT count(*) FROM banners), 1, ?, ?, ?)`, id, sha, title, kind, linkID, a.ID, at, at); err != nil {
			return err
		}
		out, err = readBanner(ctx, tx, id)
		return err
	})
	return
}

// PatchBanner applies p. The link target is only checked when the link changes, so a banner
// whose target has gone can still be edited.
func (s *Store) PatchBanner(ctx context.Context, a Actor, id string, p BannerPatch) (out Banner, err error) {
	err = s.bannerTx(ctx, func(tx *sql.Tx, at string) error {
		b, err := readBanner(ctx, tx, id)
		if err != nil {
			return err
		}
		if p.Title != nil {
			b.Title = *p.Title
			if err := maxLen(&b.Title, "title", 80); err != nil {
				return err
			}
		}
		if p.ClearLink || p.LinkKind != nil || p.LinkID != nil {
			if p.LinkKind != nil {
				b.LinkKind = *p.LinkKind
				if b.LinkKind == "NONE" {
					b.LinkID = nil
				}
			}
			if p.LinkID != nil {
				b.LinkID = p.LinkID
			}
			if p.ClearLink {
				b.LinkKind, b.LinkID = "NONE", nil
			}
			if err := checkBannerLink(ctx, tx, b.LinkKind, b.LinkID); err != nil {
				return err
			}
		}
		if p.Active != nil {
			if *p.Active && !b.Active {
				if err := checkBannerRoom(ctx, tx); err != nil {
					return err
				}
			}
			b.Active = *p.Active
		}
		if _, err := tx.ExecContext(ctx, `UPDATE banners SET title = ?, link_kind = ?, link_id = ?, active = ?, updated_at = ? WHERE id = ?`,
			b.Title, b.LinkKind, b.LinkID, b.Active, at, id); err != nil {
			return err
		}
		if p.Position != nil {
			ids, err := bannerIDs(ctx, tx)
			if err != nil {
				return err
			}
			ids = slices.DeleteFunc(ids, func(v string) bool { return v == id })
			ids = slices.Insert(ids, min(max(*p.Position, 0), len(ids)), id)
			if err := numberBanners(ctx, tx, ids); err != nil {
				return err
			}
		}
		out, err = readBanner(ctx, tx, id)
		return err
	})
	return
}

// DeleteBanner removes the row and closes the gap. The media file stays (content-addressed, may be shared).
func (s *Store) DeleteBanner(ctx context.Context, a Actor, id string) error {
	return s.bannerTx(ctx, func(tx *sql.Tx, _ string) error {
		res, err := tx.ExecContext(ctx, `DELETE FROM banners WHERE id = ?`, id)
		if err != nil {
			return err
		}
		if n, err := res.RowsAffected(); err != nil {
			return err
		} else if n == 0 {
			return ErrNotFound
		}
		ids, err := bannerIDs(ctx, tx)
		if err != nil {
			return err
		}
		return numberBanners(ctx, tx, ids)
	})
}

// PublicBanners returns the active banners by position. A link is kept only while its target
// is on the website: a visible product in a visible category, or a visible category with one.
func (s *Store) PublicBanners(ctx context.Context) ([]PublicBanner, error) {
	const visible = `FROM products p JOIN categories c ON c.id = p.category_id AND c.deleted = 0 AND c.is_hidden = 0
		WHERE p.deleted = 0 AND p.is_hidden = 0`
	rows, err := s.db.QueryContext(ctx, `SELECT b.sha, b.title, CASE
		WHEN link_kind = 'CATEGORY' AND EXISTS (SELECT 1 `+visible+` AND c.id = b.link_id) THEN '?c=' || link_id
		WHEN link_kind = 'PRODUCT' AND EXISTS (SELECT 1 `+visible+` AND p.id = b.link_id) THEN '?p=' || link_id
		ELSE '' END,
		coalesce(c.name_en, p.name_en, ''), coalesce(c.name_hi, p.name_hi)
		FROM banners b
		LEFT JOIN categories c ON b.link_kind = 'CATEGORY' AND c.id = b.link_id
		LEFT JOIN products p ON b.link_kind = 'PRODUCT' AND p.id = b.link_id
		WHERE b.active = 1 ORDER BY b.position, b.created_at, b.id`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []PublicBanner
	for rows.Next() {
		var b PublicBanner
		if err := rows.Scan(&b.Sha, &b.Title, &b.Href, &b.Name, &b.NameHI); err != nil {
			return nil, err
		}
		out = append(out, b)
	}
	return out, rows.Err()
}
