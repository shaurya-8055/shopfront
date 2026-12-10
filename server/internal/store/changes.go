package store

import (
	"context"
	"encoding/json"
)

type Change struct {
	Kind string          `json:"kind"` // "category" | "product" | "photo"
	Seq  int64           `json:"seq"`
	Data json.RawMessage `json:"data"` // the full row, same shape as the GET endpoints, including "deleted"
}

type ChangesPage struct {
	Changes []Change `json:"changes"`
	Next    int64    `json:"next"` // last seq on the page, or the request's since when empty
	HasMore bool     `json:"has_more"`
}

// Changes returns up to limit rows with seq > since, in seq order, tombstones included.
func (s *Store) Changes(ctx context.Context, since int64, limit int) (ChangesPage, error) {
	rows, err := s.db.QueryContext(ctx, `SELECT kind, seq, data FROM (
		SELECT 'category' AS kind, c.seq AS seq, `+categoryJSON+` AS data`+categoryFrom+` WHERE c.seq > ?1
		UNION ALL
		SELECT 'product', p.seq, `+productJSON+productFrom+` WHERE p.seq > ?1
		UNION ALL
		SELECT 'photo', h.seq, `+photoJSON+` FROM photos h WHERE h.seq > ?1
	) ORDER BY seq LIMIT ?2`, since, limit+1) // one extra row tells us whether there is more
	if err != nil {
		return ChangesPage{}, err
	}
	defer rows.Close()
	page := ChangesPage{Changes: []Change{}, Next: since}
	for rows.Next() {
		var c Change
		var data string
		if err := rows.Scan(&c.Kind, &c.Seq, &data); err != nil {
			return ChangesPage{}, err
		}
		c.Data = json.RawMessage(data)
		page.Changes = append(page.Changes, c)
	}
	if err := rows.Err(); err != nil {
		return ChangesPage{}, err
	}
	if len(page.Changes) > limit {
		page.Changes, page.HasMore = page.Changes[:limit], true
	}
	if n := len(page.Changes); n > 0 {
		page.Next = page.Changes[n-1].Seq
	}
	return page, nil
}
