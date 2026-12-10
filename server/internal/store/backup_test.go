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
