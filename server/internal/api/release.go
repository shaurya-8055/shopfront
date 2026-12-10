package api

import (
	_ "embed"
	"html/template"
	"log/slog"
	"net/http"

	"github.com/shaurya-8055/shopfront/server/internal/store"
)

//go:embed apppage.html
var appPageSrc string

var appPage = template.Must(template.New("app").Parse(appPageSrc))

// releaseURL is where the APK is served; config.Load already trimmed the base's trailing slash.
func (a *app) releaseURL(r store.Release) string {
	return a.d.Config.PublicBaseURL + "/media/app/" + r.FileName
}

func (a *app) latestRelease(w http.ResponseWriter, r *http.Request) {
	rel, err := a.d.Store.LatestRelease(r.Context())
	if err != nil {
		storeErr(w, err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"version_code": rel.VersionCode, "version_name": rel.VersionName, "url": a.releaseURL(rel),
		"sha256": rel.SHA256, "notes": rel.Notes, "min_supported_version_code": rel.MinSupported,
	})
}

func (a *app) appPage(w http.ResponseWriter, r *http.Request) {
	data := struct{ URL, Version string }{}
	rel, err := a.d.Store.LatestRelease(r.Context())
	switch err {
	case nil:
		data.URL, data.Version = a.releaseURL(rel), rel.VersionName
	case store.ErrNotFound:
	default:
		storeErr(w, err)
		return
	}
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	if err := appPage.Execute(w, data); err != nil {
		slog.Error("render app page", "err", err)
	}
}
