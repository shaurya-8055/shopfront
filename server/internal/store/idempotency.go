package store

import (
	"context"
	"database/sql"
	"errors"
	"time"
)

// IdemGet returns the response stored for (actorID, key), if any.
func (s *Store) IdemGet(ctx context.Context, actorID, key string) (status int, body []byte, ok bool, err error) {
	err = s.db.QueryRowContext(ctx, "SELECT status, body FROM idempotency WHERE actor_id = ? AND key = ?", actorID, key).Scan(&status, &body)
	if errors.Is(err, sql.ErrNoRows) {
		return 0, nil, false, nil
	}
	return status, body, err == nil, err
}

// IdemPut remembers the response for (actorID, key); the first one stored wins.
func (s *Store) IdemPut(ctx context.Context, actorID, key string, status int, body []byte, now time.Time) error {
	_, err := s.db.ExecContext(ctx,
		"INSERT OR IGNORE INTO idempotency (actor_id, key, status, body, created_at) VALUES (?, ?, ?, ?, ?)",
		actorID, key, status, body, ts(now))
	return err
}

// IdemPurge deletes entries created before the cutoff and returns how many.
func (s *Store) IdemPurge(ctx context.Context, before time.Time) (int64, error) {
	res, err := s.db.ExecContext(ctx, "DELETE FROM idempotency WHERE created_at < ?", ts(before))
	if err != nil {
		return 0, err
	}
	return res.RowsAffected()
}
