// Package store is the SQLite persistence layer.
package store

import (
	"context"
	"database/sql"

	_ "modernc.org/sqlite"
)

type Store struct{ db *sql.DB }

// Open opens (creating if needed) the database at path and applies pending migrations.
func Open(path string) (*Store, error) {
	db, err := sql.Open("sqlite", "file:"+path+
		"?_pragma=journal_mode(WAL)&_pragma=foreign_keys(1)&_pragma=busy_timeout(5000)")
	if err != nil {
		return nil, err
	}
	// ponytail: one connection serialises writes and keeps seq order = commit order; split reader/writer pools if reads ever queue
	db.SetMaxOpenConns(1)
	if err := migrate(db); err != nil {
		db.Close()
		return nil, err
	}
	return &Store{db}, nil
}

func (s *Store) Close() error { return s.db.Close() }

func (s *Store) Ping(ctx context.Context) error { return s.db.PingContext(ctx) }

// nextSeq returns the next global change counter value; call inside the write's transaction.
func (s *Store) nextSeq(tx *sql.Tx) (int64, error) {
	var v int64
	err := tx.QueryRow("UPDATE counters SET value = value + 1 WHERE name = 'seq' RETURNING value").Scan(&v)
	return v, err
}
