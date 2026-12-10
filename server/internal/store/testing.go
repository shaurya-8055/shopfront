package store

import (
	"path/filepath"
	"testing"
	"time"
)

// OpenTest opens a fresh migrated database in t.TempDir(), closed on cleanup.
func OpenTest(t *testing.T) *Store {
	t.Helper()
	s, err := Open(filepath.Join(t.TempDir(), "test.db"))
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { s.Close() })
	return s
}

// CreateTestDevice inserts a device row and returns its bearer token. Task 9 adds real pairing.
func CreateTestDevice(t *testing.T, s *Store, name string) string {
	t.Helper()
	token := NewToken("d_")
	_, err := s.db.Exec(
		`INSERT INTO devices (id, kind, name, token_hash, pin_hash, paired_by, created_at)
		 VALUES (?, 'TABLET', ?, ?, 'test-pin-hash', 'test', ?)`,
		randomString(16), name, HashToken(token), ts(time.Now()))
	if err != nil {
		t.Fatal(err)
	}
	return token
}

// NextSeqForTest advances the global change counter in its own transaction, as a real write would, and returns it.
func NextSeqForTest(t *testing.T, s *Store) int64 {
	t.Helper()
	tx, err := s.db.Begin()
	if err != nil {
		t.Fatal(err)
	}
	v, err := s.nextSeq(tx)
	if err != nil {
		tx.Rollback()
		t.Fatal(err)
	}
	if err := tx.Commit(); err != nil {
		t.Fatal(err)
	}
	return v
}

// NewTestID returns a random canonical lowercase UUIDv7 (the client-generated ID format).
func NewTestID() string { return newID() }

// TapCountForTest returns the stored tap count for a product and day.
func (s *Store) TapCountForTest(t *testing.T, productID, day string) int64 {
	t.Helper()
	var n int64
	if err := s.db.QueryRow(`SELECT count FROM tap_counts WHERE product_id = ? AND day = ?`, productID, day).Scan(&n); err != nil {
		t.Fatal(err)
	}
	return n
}
