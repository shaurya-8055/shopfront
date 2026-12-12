package api

import (
	"crypto/sha256"
	"embed"
	"encoding/hex"
	"net/http"
	"path"
	"strings"
)

//go:embed web
var webFS embed.FS

var assetTypes = map[string]string{
	".css":   "text/css; charset=utf-8",
	".mjs":   "text/javascript; charset=utf-8",
	".woff2": "font/woff2",
	".webp":  "image/webp",
	".txt":   "text/plain; charset=utf-8",
}

type asset struct {
	body []byte
	ctyp string
	ver  string
}

var assets = loadAssets()

func loadAssets() map[string]asset {
	m := map[string]asset{}
	ents, _ := webFS.ReadDir("web")
	for _, e := range ents {
		n := e.Name()
		ct, ok := assetTypes[path.Ext(n)]
		if e.IsDir() || !ok || strings.HasPrefix(n, ".") || strings.HasSuffix(n, ".test.mjs") {
			continue
		}
		b, _ := webFS.ReadFile("web/" + n)
		v := assetVersion(b)
		if n == "app.mjs" { // app.mjs imports ./cart.mjs unversioned, so cart changes must bust it too
			cart, _ := webFS.ReadFile("web/cart.mjs")
			v = assetVersion(b, cart)
		}
		m[n] = asset{b, ct, v}
	}
	return m
}

// assetVersion is the first 8 hex chars of sha256 over the parts.
func assetVersion(parts ...[]byte) string {
	h := sha256.New()
	for _, p := range parts {
		h.Write(p)
	}
	return hex.EncodeToString(h.Sum(nil))[:8]
}

func assetURL(name string) string {
	a, ok := assets[name]
	if !ok {
		return "/assets/" + name
	}
	return "/assets/" + name + "?v=" + a.ver
}

func (a *app) getAsset(w http.ResponseWriter, r *http.Request) {
	f, ok := assets[r.PathValue("name")] // names with "/" or a leading "." are never in the map
	if !ok {
		writeError(w, http.StatusNotFound, "not_found", "Not found.", nil)
		return
	}
	w.Header().Set("Content-Type", f.ctyp)
	w.Header().Set("Cache-Control", "public, max-age=31536000, immutable")
	w.Write(f.body)
}
