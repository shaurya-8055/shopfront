// Package api holds the HTTP handlers.
package api

import (
	"net/http"
	"time"

	"github.com/shaurya-8055/shopfront/server/internal/auth"
	"github.com/shaurya-8055/shopfront/server/internal/config"
	"github.com/shaurya-8055/shopfront/server/internal/store"
)

// Deps are the handlers' dependencies; it grows as later tasks add features.
type Deps struct {
	Store    *store.Store
	Verifier auth.Verifier
	Config   config.Config
	Now      func() time.Time
}

type app struct {
	d         Deps
	ipLim     *limiter // unauthenticated and bad-token requests, per client IP
	tokenLim  *limiter // authenticated requests, per token
	publicLim *limiter // the public catalogue page, per client IP; separate so browsing never touches sign-in
	idemLocks keyLocks
}

func New(d Deps) http.Handler {
	if d.Now == nil {
		d.Now = time.Now
	}
	a := &app{d: d, ipLim: newLimiter(20, 10), tokenLim: newLimiter(120, 30), publicLim: newLimiter(120, 30)}
	mux := http.NewServeMux()
	mux.HandleFunc("GET /healthz", a.healthz)
	mux.HandleFunc("POST /api/v1/auth/google", a.ipLimit(a.googleSignIn))
	mux.HandleFunc("POST /api/v1/auth/logout", a.requireUser(a.logout))
	mux.HandleFunc("GET /api/v1/me", a.requireUser(a.me))
	mux.HandleFunc("GET /api/v1/users", a.requireAdmin(a.listUsers))
	mux.HandleFunc("PATCH /api/v1/users/{id}", a.requireAdmin(a.idempotent(a.patchUser)))
	mux.HandleFunc("POST /api/v1/categories", a.requireUser(a.idempotent(a.createCategory)))
	mux.HandleFunc("PATCH /api/v1/categories/{id}", a.requireUser(a.idempotent(a.patchCategory)))
	mux.HandleFunc("POST /api/v1/products", a.requireUser(a.idempotent(a.createProduct)))
	mux.HandleFunc("GET /api/v1/products/{id}", a.requireUser(a.getProduct))
	mux.HandleFunc("PATCH /api/v1/products/{id}", a.requireUser(a.idempotent(a.patchProduct)))
	mux.HandleFunc("DELETE /api/v1/products/{id}", a.requireUser(a.idempotent(a.deleteProduct)))
	mux.HandleFunc("PUT /api/v1/products/{id}/price", a.requireUser(a.idempotent(a.setPrice)))
	mux.HandleFunc("GET /api/v1/products/{id}/price-history", a.requireUser(a.priceHistory))
	mux.HandleFunc("PUT /api/v1/media/{sha}", a.requireUser(a.idempotent(a.putMedia)))
	mux.HandleFunc("POST /api/v1/products/{id}/photos", a.requireUser(a.idempotent(a.addPhoto)))
	mux.HandleFunc("PATCH /api/v1/photos/{id}", a.requireUser(a.idempotent(a.patchPhoto)))
	mux.HandleFunc("DELETE /api/v1/photos/{id}", a.requireUser(a.idempotent(a.deletePhoto)))
	mux.HandleFunc("POST /api/v1/bulk-price/preview", a.requireAdmin(a.idempotent(a.bulkPreview)))
	mux.HandleFunc("POST /api/v1/bulk-price/apply", a.requireAdmin(a.idempotent(a.bulkApply)))
	mux.HandleFunc("POST /api/v1/bulk-price/{id}/undo", a.requireAdmin(a.idempotent(a.bulkUndo)))
	mux.HandleFunc("GET /api/v1/bulk-price/{id}/undo-preview", a.requireAdmin(a.bulkUndoPreview))
	mux.HandleFunc("GET /api/v1/banners", a.requireAdmin(a.listBanners))
	mux.HandleFunc("POST /api/v1/banners", a.requireAdmin(a.idempotent(a.createBanner)))
	mux.HandleFunc("PATCH /api/v1/banners/{id}", a.requireAdmin(a.idempotent(a.patchBanner)))
	mux.HandleFunc("DELETE /api/v1/banners/{id}", a.requireAdmin(a.idempotent(a.deleteBanner)))
	mux.HandleFunc("POST /api/v1/devices/pairing-codes", a.requireAdmin(a.idempotent(a.createPairingCode)))
	mux.HandleFunc("POST /api/v1/devices/redeem", a.ipLimit(a.redeemPairingCode))
	mux.HandleFunc("GET /api/v1/devices", a.requireAdmin(a.listDevices))
	mux.HandleFunc("DELETE /api/v1/devices/{id}", a.requireAdmin(a.idempotent(a.revokeDevice)))
	mux.HandleFunc("POST /api/v1/taps", a.requireDevice(a.idempotent(a.postTaps)))
	mux.HandleFunc("GET /api/v1/stats/top-products", a.requireAdmin(a.topProducts))
	mux.HandleFunc("GET /api/v1/app/latest", a.ipLimit(a.latestRelease))
	mux.HandleFunc("GET /app", a.ipLimit(a.appPage))
	mux.HandleFunc("GET /api/v1/changes", a.requireUserOrDevice(a.changes))
	mux.HandleFunc("GET /assets/{name}", a.getAsset)
	mux.HandleFunc("GET /media/{path...}", a.getMedia)
	mux.HandleFunc("GET /{$}", a.publicLimit(a.publicPage))
	mux.HandleFunc("GET /robots.txt", a.publicLimit(a.robots))
	mux.HandleFunc("/", func(w http.ResponseWriter, r *http.Request) {
		writeError(w, http.StatusNotFound, "not_found", "Not found.", nil)
	})
	return mux
}

func (a *app) healthz(w http.ResponseWriter, r *http.Request) {
	db := a.d.Store.Ping(r.Context()) == nil
	status := http.StatusOK
	if !db {
		status = http.StatusServiceUnavailable
	}
	writeJSON(w, status, struct {
		OK bool `json:"ok"`
		DB bool `json:"db"`
	}{db, db})
}
