package store

import (
	"context"
	"time"
)

type TapCount struct {
	ProductID string `json:"product_id"`
	Day       string `json:"day"`
	Count     int64  `json:"count"`
}

type TopProduct struct {
	ProductID string `json:"product_id"`
	NameEN    string `json:"name_en"`
	Count     int64  `json:"count"`
}

// AddTaps adds the counts to tap_counts in one transaction. Taps are not catalogue rows: no seq, no change entry.
func (s *Store) AddTaps(ctx context.Context, counts []TapCount) error {
	if len(counts) < 1 || len(counts) > 1000 {
		return verr("counts", "must have 1 to 1000 entries")
	}
	for _, c := range counts {
		if !idRE.MatchString(c.ProductID) {
			return verr("product_id", "must be a lowercase UUIDv7")
		}
		if _, err := time.Parse("2006-01-02", c.Day); err != nil {
			return verr("day", "must be a date like 2026-12-10")
		}
		if c.Count < 1 || c.Count > 100_000 {
			return verr("count", "must be between 1 and 100000")
		}
	}
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return err
	}
	defer tx.Rollback()
	for _, c := range counts {
		if _, err := tx.ExecContext(ctx,
			`INSERT INTO tap_counts (product_id, day, count) VALUES (?, ?, ?)
			 ON CONFLICT(product_id, day) DO UPDATE SET count = count + excluded.count`,
			c.ProductID, c.Day, c.Count); err != nil {
			return err
		}
	}
	return tx.Commit()
}

// TopProducts sums counts for days in [from, to] (YYYY-MM-DD), skipping deleted and unknown products.
func (s *Store) TopProducts(ctx context.Context, from, to string) ([]TopProduct, error) {
	rows, err := s.db.QueryContext(ctx,
		`SELECT p.id, p.name_en, SUM(t.count) AS n FROM tap_counts t JOIN products p ON p.id = t.product_id
		 WHERE t.day >= ? AND t.day <= ? AND p.deleted = 0
		 GROUP BY p.id ORDER BY n DESC, p.name_en LIMIT 20`, from, to)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []TopProduct{}
	for rows.Next() {
		var p TopProduct
		if err := rows.Scan(&p.ProductID, &p.NameEN, &p.Count); err != nil {
			return nil, err
		}
		out = append(out, p)
	}
	return out, rows.Err()
}
