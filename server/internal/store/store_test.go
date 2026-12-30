package store

import (
	"context"
	"path/filepath"
	"testing"
)

func userVersion(t *testing.T, s *Store) int {
	t.Helper()
	var v int
	if err := s.db.QueryRow("PRAGMA user_version").Scan(&v); err != nil {
		t.Fatal(err)
	}
	return v
}

func TestOpen_AppliesMigrations(t *testing.T) {
	s := OpenTest(t)
	if v := userVersion(t, s); v != 2 {
		t.Fatalf("user_version = %d, want 2", v)
	}
	for _, tbl := range []string{"counters", "users", "sessions", "devices", "pairing_codes", "categories",
		"products", "photos", "price_changes", "bulks", "idempotency", "tap_counts", "releases", "banners"} {
		var n int
		if err := s.db.QueryRow("SELECT count(*) FROM sqlite_master WHERE type='table' AND name=?", tbl).Scan(&n); err != nil || n != 1 {
			t.Errorf("table %s missing (n=%d err=%v)", tbl, n, err)
		}
	}
	if err := s.Ping(context.Background()); err != nil {
		t.Errorf("ping: %v", err)
	}
}

func TestOpen_Idempotent(t *testing.T) {
	path := filepath.Join(t.TempDir(), "a.db")
	s, err := Open(path)
	if err != nil {
		t.Fatal(err)
	}
	s.Close()
	s, err = Open(path)
	if err != nil {
		t.Fatal(err)
	}
	defer s.Close()
	if v := userVersion(t, s); v != 2 {
		t.Fatalf("user_version = %d, want 2", v)
	}
}

func TestNextSeq_Monotonic(t *testing.T) {
	s := OpenTest(t)
	for want := int64(1); want <= 3; want++ {
		tx, err := s.db.Begin()
		if err != nil {
			t.Fatal(err)
		}
		got, err := s.nextSeq(tx)
		if err != nil {
			t.Fatal(err)
		}
		if err := tx.Commit(); err != nil {
			t.Fatal(err)
		}
		if got != want {
			t.Fatalf("seq = %d, want %d", got, want)
		}
	}
}
