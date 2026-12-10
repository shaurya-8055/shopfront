package store

import (
	"context"
	"os"
	"path/filepath"
	"sort"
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
	files, err := filepath.Glob(filepath.Join(outDir, "shopfront-*.db"))
	if err != nil {
		return path, err
	}
	sort.Strings(files)
	for len(files) > keep {
		if err := os.Remove(files[0]); err != nil {
			return path, err
		}
		files = files[1:]
	}
	return path, nil
}
