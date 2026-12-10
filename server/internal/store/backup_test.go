package store

import (
	"context"
	"os"
	"path/filepath"
	"testing"
	"time"
)

func TestBackup_KeepsNewest14(t *testing.T) {
	s := OpenTest(t)
	out := filepath.Join(t.TempDir(), "bk")
	now := time.Date(2026, 12, 1, 3, 0, 0, 0, time.UTC)
	var last string
	for i := 0; i < 16; i++ {
		p, err := s.Backup(context.Background(), out, now.AddDate(0, 0, i), 14)
		if err != nil {
			t.Fatal(err)
		}
		last = p
	}
	files, _ := filepath.Glob(filepath.Join(out, "shopfront-*.db"))
	if len(files) != 14 {
		t.Fatalf("%d backups, want 14", len(files))
	}
	if filepath.Base(last) != "shopfront-20261216T030000Z.db" {
		t.Fatalf("newest = %s", last)
	}
	b, err := Open(last)
	if err != nil {
		t.Fatal(err)
	}
	defer b.Close()
	var n int
	if err := b.db.QueryRow(`SELECT count(*) FROM releases`).Scan(&n); err != nil || n != 0 {
		t.Fatalf("backup not a valid migrated DB: %v", err)
	}
	if _, err := os.Stat(filepath.Join(out, "shopfront-20261201T030000Z.db")); err == nil {
		t.Fatal("oldest backup not pruned")
	}
}

func TestBackup_PruneFailureStillReturnsPath(t *testing.T) {
	s := OpenTest(t)
	out := filepath.Join(t.TempDir(), "bk")
	now := time.Date(2026, 12, 1, 3, 0, 0, 0, time.UTC)
	// an old "backup" that cannot be removed: a non-empty directory
	old := filepath.Join(out, "shopfront-20250101T000000Z.db")
	os.MkdirAll(filepath.Join(old, "x"), 0o700)
	p, err := s.Backup(context.Background(), out, now, 1)
	if err != nil || p == "" {
		t.Fatalf("Backup = %q, %v; want path and nil error", p, err)
	}
	if _, err := os.Stat(p); err != nil {
		t.Fatal(err)
	}
}

func TestBackup_OutDirWithGlobChars(t *testing.T) {
	s := OpenTest(t)
	out := filepath.Join(t.TempDir(), "bk[1]")
	now := time.Date(2026, 12, 1, 3, 0, 0, 0, time.UTC)
	for i := 0; i < 3; i++ {
		if _, err := s.Backup(context.Background(), out, now.AddDate(0, 0, i), 2); err != nil {
			t.Fatal(err)
		}
	}
	es, _ := os.ReadDir(out)
	if len(es) != 2 {
		t.Fatalf("%d files, want 2", len(es))
	}
}
