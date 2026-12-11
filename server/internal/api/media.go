package api

import (
	"crypto/sha256"
	"encoding/hex"
	"errors"
	"io"
	"log/slog"
	"net/http"
	"os"
	"path/filepath"
	"regexp"
	"strings"
	"time"

	"github.com/shaurya-8055/shopfront/server/internal/store"
)

const maxMedia = 2 << 20

// mediaReadWindow is how long one upload may take to arrive (a var so a test can shorten it).
var mediaReadWindow = 2 * time.Minute

func mediaPath(dir, sha string) string { return filepath.Join(dir, sha+".webp") }

func tooLarge(w http.ResponseWriter) {
	writeError(w, http.StatusRequestEntityTooLarge, "too_large", "Image files can be at most 2 MB.", nil)
}

// putMedia stores a WebP under its SHA-256. The body goes to a temp file while it is hashed and is renamed
// into place only once it checks out; the deferred Remove clears the temp file on every other path.
func (a *app) putMedia(w http.ResponseWriter, r *http.Request) {
	// A 2 MB upload over a slow mobile link can outlast the server's 30 s ReadTimeout.
	if err := http.NewResponseController(w).SetReadDeadline(time.Now().Add(mediaReadWindow)); err != nil && !errors.Is(err, http.ErrNotSupported) {
		slog.Error("extend read deadline", "err", err)
	}
	sha := r.PathValue("sha")
	if !store.ShaRE.MatchString(sha) {
		invalid(w, "sha", "The hash in the URL must be 64 lowercase hex characters.")
		return
	}
	if r.ContentLength > maxMedia {
		tooLarge(w)
		return
	}
	dir := a.d.Config.MediaDir
	f, err := os.CreateTemp(dir, "*.tmp")
	if err != nil {
		storeErr(w, err)
		return
	}
	defer os.Remove(f.Name()) // no-op after a successful rename
	defer f.Close()

	h := sha256.New()
	n, err := io.Copy(io.MultiWriter(f, h), http.MaxBytesReader(w, r.Body, maxMedia))
	var tl *http.MaxBytesError
	switch {
	case errors.As(err, &tl):
		tooLarge(w)
		return
	case err != nil:
		noStore(w) // a retry with the same key must be allowed to succeed
		invalid(w, "", "Upload incomplete.")
		return
	}
	var head [12]byte
	if _, err := f.ReadAt(head[:], 0); err != nil || string(head[:4]) != "RIFF" || string(head[8:]) != "WEBP" {
		invalid(w, "", "Not a WebP image.")
		return
	}
	if hex.EncodeToString(h.Sum(nil)) != sha {
		writeError(w, http.StatusUnprocessableEntity, "hash_mismatch", "The file's SHA-256 does not match the hash in the URL.", nil)
		return
	}
	final := mediaPath(dir, sha)
	if _, err := os.Stat(final); err == nil {
		writeJSON(w, http.StatusOK, map[string]any{"sha": sha, "size": n})
		return
	}
	// 0644: CreateTemp makes 0600, and files must stay readable by whoever inspects them; Go serves them, so 0644 is for operators and backups.
	// One after another, rename last: a failed step must never publish a file.
	for _, step := range []func() error{f.Sync, f.Close, func() error { return os.Chmod(f.Name(), 0o644) }, func() error { return os.Rename(f.Name(), final) }} {
		if err := step(); err != nil {
			storeErr(w, err)
			return
		}
	}
	syncDir(dir)
	writeJSON(w, http.StatusCreated, map[string]any{"sha": sha, "size": n})
}

// syncDir flushes the directory entry of a just-renamed file; the file is already in place, so failure is only logged.
func syncDir(dir string) {
	d, err := os.Open(dir)
	if err == nil {
		err = d.Sync()
		d.Close()
	}
	if err != nil {
		slog.Error("sync media dir", "err", err)
	}
}

// mediaWriteWindow is how long one download may take (a var so a test can shorten it); an APK on a slow link outlasts the 30 s WriteTimeout.
var mediaWriteWindow = 10 * time.Minute

var apkRE = regexp.MustCompile(`^app/shopfront-[0-9]+\.apk$`)

// getMedia serves uploaded photos and published APKs straight from MEDIA_DIR. Only two name shapes are
// allowed and files are opened through os.Root, so a symlink can never lead outside MEDIA_DIR.
// The immutable cache header is set only on a hit, so a 404 for a not-yet-uploaded photo is not cached.
func (a *app) getMedia(w http.ResponseWriter, r *http.Request) {
	name, ctype := r.PathValue("path"), ""
	switch {
	case strings.HasSuffix(name, ".webp") && store.ShaRE.MatchString(strings.TrimSuffix(name, ".webp")):
		ctype = "image/webp"
	case apkRE.MatchString(name):
		ctype = "application/vnd.android.package-archive"
	}
	if ctype != "" {
		if root, err := os.OpenRoot(a.d.Config.MediaDir); err == nil {
			defer root.Close()
			if f, err := root.Open(name); err == nil {
				defer f.Close()
				if fi, err := f.Stat(); err == nil && fi.Mode().IsRegular() {
					if err := http.NewResponseController(w).SetWriteDeadline(time.Now().Add(mediaWriteWindow)); err != nil && !errors.Is(err, http.ErrNotSupported) {
						slog.Error("extend write deadline", "err", err)
					}
					w.Header().Set("Content-Type", ctype)
					w.Header().Set("Cache-Control", "public, max-age=31536000, immutable")
					http.ServeContent(w, r, name, fi.ModTime(), f)
					return
				}
			}
		}
	}
	writeError(w, http.StatusNotFound, "not_found", "Not found.", nil)
}

var photoKeys = []string{"position", "sha_thumb", "sha_medium", "sha_full", "width", "height"}

func (a *app) addPhoto(w http.ResponseWriter, r *http.Request) {
	p, _, good := decodeBody[store.Photo](w, r, append([]string{"id"}, photoKeys...)...)
	if !good {
		return
	}
	p.ProductID = r.PathValue("id")
	// Shape errors win over file checks, so a malformed hash is not reported as a missing upload.
	if err := store.ValidatePhoto(p); err != nil {
		storeErr(w, err)
		return
	}
	for _, f := range []struct{ name, sha string }{{"sha_thumb", p.ShaThumb}, {"sha_medium", p.ShaMedium}, {"sha_full", p.ShaFull}} {
		if _, err := os.Stat(mediaPath(a.d.Config.MediaDir, f.sha)); err != nil {
			invalid(w, f.name, "upload media first")
			return
		}
	}
	out, err := a.d.Store.AddPhoto(r.Context(), actorFrom(r), p)
	created(w, out, err)
}

func (a *app) patchPhoto(w http.ResponseWriter, r *http.Request) {
	p, _, good := decodeBody[store.PhotoPatch](w, r, "position")
	if !good {
		return
	}
	out, err := a.d.Store.PatchPhoto(r.Context(), actorFrom(r), r.PathValue("id"), p)
	ok(w, out, err)
}

func (a *app) deletePhoto(w http.ResponseWriter, r *http.Request) {
	if err := a.d.Store.DeletePhoto(r.Context(), actorFrom(r), r.PathValue("id")); err != nil {
		storeErr(w, err)
		return
	}
	w.WriteHeader(http.StatusNoContent)
}
