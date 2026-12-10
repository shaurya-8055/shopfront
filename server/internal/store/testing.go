package store

import (
	"path/filepath"
	"testing"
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
