package store

import (
	"context"
	"log/slog"
	"os"
	"path/filepath"
	"sort"
	"strings"
	"time"
)

// Backup writes a consistent copy of the database to outDir/shopfront-<UTC timestamp>.db, then deletes
// all but the newest keep backups there. The timestamps sort, so name order is age order.
func (s *Store) Backup(ctx context.Context, outDir string, now time.Time, keep int) (string, error) {
	if err := os.MkdirAll(outDir, 0o700); err != nil { // backups hold user emails
		return "", err
	}
	path := filepath.Join(outDir, "shopfront-"+now.UTC().Format("20060102T150405Z")+".db")
	if _, err := s.db.ExecContext(ctx, `VACUUM INTO ?`, path); err != nil {
		return "", err
	}
	// The snapshot is safe; a prune failure is logged, not returned, so backup.sh still uploads it.
	entries, err := os.ReadDir(outDir) // sorted by name = age
	if err != nil {
		slog.Error("backup prune: list", "err", err)
		return path, nil
	}
	var files []string
	for _, e := range entries {
		if n := e.Name(); strings.HasPrefix(n, "shopfront-") && strings.HasSuffix(n, ".db") {
			files = append(files, n)
		}
	}
	sort.Strings(files)
	for len(files) > keep {
		if err := os.Remove(filepath.Join(outDir, files[0])); err != nil {
			slog.Error("backup prune: remove", "err", err)
			return path, nil
		}
		files = files[1:]
	}
	return path, nil
}
