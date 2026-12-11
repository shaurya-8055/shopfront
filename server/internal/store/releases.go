package store

import (
	"context"
	"crypto/sha256"
	"database/sql"
	"encoding/hex"
	"errors"
	"fmt"
	"io"
	"log/slog"
	"os"
	"path/filepath"
	"time"
)

// Release is one published APK. FileName and SHA256 are filled by PublishAPK.
type Release struct {
	VersionCode  int64
	VersionName  string
	FileName     string
	SHA256       string
	Notes        *string
	MinSupported int64
	CreatedAt    string
}

// LatestRelease returns the release with the highest version code, or ErrNotFound.
func (s *Store) LatestRelease(ctx context.Context) (Release, error) {
	var r Release
	err := s.db.QueryRowContext(ctx, `SELECT version_code, version_name, file_name, sha256, notes, min_supported_version_code, created_at
		FROM releases ORDER BY version_code DESC LIMIT 1`).
		Scan(&r.VersionCode, &r.VersionName, &r.FileName, &r.SHA256, &r.Notes, &r.MinSupported, &r.CreatedAt)
	if errors.Is(err, sql.ErrNoRows) {
		err = ErrNotFound
	}
	return r, err
}

// PublishAPK copies srcPath to mediaDir/app/shopfront-<code>.apk and records the release.
// The copy goes to a temp file and is renamed into place only after the version check and insert succeed,
// so a refused or failed publish leaves nothing in mediaDir/app.
func (s *Store) PublishAPK(ctx context.Context, mediaDir, srcPath string, r Release, now time.Time) (Release, error) {
	switch {
	case r.VersionName == "":
		return r, verr("version_name", "is required")
	case r.MinSupported < 1 || r.MinSupported > r.VersionCode:
		return r, verr("min_supported", "must be between 1 and the version code")
	}
	src, err := os.Open(srcPath)
	if err != nil {
		return r, err
	}
	defer src.Close()
	dir := filepath.Join(mediaDir, "app")
	if err := os.MkdirAll(dir, 0o755); err != nil {
		return r, err
	}
	f, err := os.CreateTemp(dir, "*.tmp")
	if err != nil {
		return r, err
	}
	defer os.Remove(f.Name()) // no-op after a successful rename
	defer f.Close()

	h := sha256.New()
	if _, err := io.Copy(io.MultiWriter(f, h), src); err != nil {
		return r, err
	}
	var magic [4]byte
	if _, err := f.ReadAt(magic[:], 0); err != nil || string(magic[:]) != "PK\x03\x04" {
		return r, verr("file", "not an APK (a zip file)")
	}
	r.FileName = fmt.Sprintf("shopfront-%d.apk", r.VersionCode)
	r.SHA256 = hex.EncodeToString(h.Sum(nil))
	r.CreatedAt = ts(now)
	final := filepath.Join(dir, r.FileName)

	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return r, err
	}
	defer tx.Rollback()
	var latest int64
	if err := tx.QueryRowContext(ctx, `SELECT COALESCE(MAX(version_code), 0) FROM releases`).Scan(&latest); err != nil {
		return r, err
	}
	if r.VersionCode <= latest {
		return r, verr("version_code", fmt.Sprintf("must be greater than the latest release (%d)", latest))
	}
	if _, err := tx.ExecContext(ctx, `INSERT INTO releases (version_code, version_name, file_name, sha256, notes, min_supported_version_code, created_at)
		VALUES (?, ?, ?, ?, ?, ?, ?)`, r.VersionCode, r.VersionName, r.FileName, r.SHA256, r.Notes, r.MinSupported, r.CreatedAt); err != nil {
		return r, err
	}
	// 0644: the Go server serves these files; 0644 keeps them readable by operators and backups. One after another, rename last.
	for _, step := range []func() error{f.Sync, f.Close, func() error { return os.Chmod(f.Name(), 0o644) }, func() error { return os.Rename(f.Name(), final) }} {
		if err := step(); err != nil {
			return r, err
		}
	}
	if d, err := os.Open(dir); err == nil { // flush the rename; the file is already in place, so only log
		if err := d.Sync(); err != nil {
			slog.Error("sync release dir", "err", err)
		}
		d.Close()
	} else {
		slog.Error("sync release dir", "err", err)
	}
	if err := tx.Commit(); err != nil {
		os.Remove(final)
		return r, err
	}
	return r, nil
}
