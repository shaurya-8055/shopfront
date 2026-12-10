package store

import (
	"context"
	"database/sql"
	"regexp"
)

// Photo is the row shape shared by the photo endpoints and the changes feed. The three sha fields name
// files in MEDIA_DIR (<sha>.webp); the server never processes images.
type Photo struct {
	ID        string  `json:"id"`
	ProductID string  `json:"product_id"`
	Position  int     `json:"position"`
	ShaThumb  string  `json:"sha_thumb"`
	ShaMedium string  `json:"sha_medium"`
	ShaFull   string  `json:"sha_full"`
	Width     int     `json:"width"`
	Height    int     `json:"height"`
	CreatedAt string  `json:"created_at"`
	Seq       int64   `json:"seq"`
	Deleted   bool    `json:"deleted"`
	UpdatedAt string  `json:"updated_at"`
	UpdatedBy *string `json:"updated_by"`
}

type PhotoPatch struct {
	Position *int `json:"position"`
}

// ShaRE is the form of a media hash; it also keeps path tricks out of file names.
var ShaRE = regexp.MustCompile(`^[0-9a-f]{64}$`)

const maxPhotoPosition = 3 // up to 4 photos, 0 is the cover

func readPhoto(ctx context.Context, q queryer, id string) (Photo, error) {
	return readRow[Photo](ctx, q, `SELECT `+photoJSON+` FROM photos h WHERE h.id = ?`, id)
}

func validPosition(p int) error {
	if p < 0 || p > maxPhotoPosition {
		return verr("position", "must be 0 to 3")
	}
	return nil
}

func ValidatePhoto(p Photo) error {
	if !idRE.MatchString(p.ID) {
		return verr("id", "must be a lowercase UUIDv7")
	}
	if err := validPosition(p.Position); err != nil {
		return err
	}
	for _, f := range []struct{ name, sha string }{{"sha_thumb", p.ShaThumb}, {"sha_medium", p.ShaMedium}, {"sha_full", p.ShaFull}} {
		if !ShaRE.MatchString(f.sha) {
			return verr(f.name, "must be 64 lowercase hex characters")
		}
	}
	switch {
	case p.Width < 1 || p.Width > 10000:
		return verr("width", "must be 1 to 10000")
	case p.Height < 1 || p.Height > 10000:
		return verr("height", "must be 1 to 10000")
	}
	return nil
}

// AddPhoto inserts a photo row. The caller has already checked that its files exist in MEDIA_DIR.
func (s *Store) AddPhoto(ctx context.Context, a Actor, p Photo) (out Photo, err error) {
	if err = ValidatePhoto(p); err != nil {
		return
	}
	err = s.write(ctx, func(tx *sql.Tx, seq int64, at string) error {
		if ok, err := exists(ctx, tx, "photos", p.ID); err != nil {
			return err
		} else if ok {
			return ErrAlreadyExists
		}
		prod, err := readProduct(ctx, tx, p.ProductID)
		if err != nil {
			return err
		}
		if prod.Deleted {
			return ErrDeleted
		}
		if _, err := tx.ExecContext(ctx, `INSERT INTO photos (id, product_id, position, sha_thumb, sha_medium, sha_full, width, height,
			created_at, seq, deleted, updated_at, updated_by) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?)`,
			p.ID, p.ProductID, p.Position, p.ShaThumb, p.ShaMedium, p.ShaFull, p.Width, p.Height, at, seq, at, a.ID); err != nil {
			return err
		}
		out, err = readPhoto(ctx, tx, p.ID)
		return err
	})
	return
}

func (s *Store) PatchPhoto(ctx context.Context, a Actor, id string, p PhotoPatch) (out Photo, err error) {
	if p.Position == nil {
		return out, verr("position", "is required")
	}
	if err = validPosition(*p.Position); err != nil {
		return
	}
	err = s.write(ctx, func(tx *sql.Tx, seq int64, at string) error {
		cur, err := readPhoto(ctx, tx, id)
		if err != nil {
			return err
		}
		if cur.Deleted {
			return ErrDeleted
		}
		if _, err := tx.ExecContext(ctx, `UPDATE photos SET position = ?, seq = ?, updated_at = ?, updated_by = ? WHERE id = ?`, *p.Position, seq, at, a.ID, id); err != nil {
			return err
		}
		out, err = readPhoto(ctx, tx, id)
		return err
	})
	return
}

// DeletePhoto tombstones the row; the media files stay, since other rows may share a hash.
func (s *Store) DeletePhoto(ctx context.Context, a Actor, id string) error {
	return s.write(ctx, func(tx *sql.Tx, seq int64, at string) error {
		cur, err := readPhoto(ctx, tx, id)
		if err != nil {
			return err
		}
		if cur.Deleted {
			return ErrDeleted
		}
		_, err = tx.ExecContext(ctx, `UPDATE photos SET deleted = 1, seq = ?, updated_at = ?, updated_by = ? WHERE id = ?`, seq, at, a.ID, id)
		return err
	})
}
