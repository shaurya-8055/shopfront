package api

import (
	"context"
	"errors"
	"log/slog"
	"net"
	"net/http"
	"strings"
	"sync"

	"golang.org/x/time/rate"

	"github.com/shaurya-8055/shopfront/server/internal/store"
)

type Actor = store.Actor

type ctxKey struct{}

func actorFrom(r *http.Request) Actor {
	a, _ := r.Context().Value(ctxKey{}).(Actor)
	return a
}

// limiter hands out one token bucket per key.
// ponytail: in-memory, one process; move to the DB if we ever run two
type limiter struct {
	mu    sync.Mutex
	m     map[string]*rate.Limiter
	r     rate.Limit
	burst int
}

func newLimiter(perMinute, burst int) *limiter {
	return &limiter{m: map[string]*rate.Limiter{}, r: rate.Limit(float64(perMinute) / 60), burst: burst}
}

func (l *limiter) allow(key string) bool {
	l.mu.Lock()
	defer l.mu.Unlock()
	lim, ok := l.m[key]
	if !ok {
		lim = rate.NewLimiter(l.r, l.burst)
		l.m[key] = lim
	}
	return lim.Allow()
}

// clientIP trusts X-Forwarded-For's last entry only when the peer is loopback (Caddy).
func clientIP(r *http.Request) string {
	host, _, err := net.SplitHostPort(r.RemoteAddr)
	if err != nil {
		host = r.RemoteAddr
	}
	if ip := net.ParseIP(host); ip != nil && ip.IsLoopback() {
		if xff := r.Header.Get("X-Forwarded-For"); xff != "" {
			parts := strings.Split(xff, ",")
			return strings.TrimSpace(parts[len(parts)-1])
		}
	}
	return host
}

func bearer(r *http.Request) string {
	h := r.Header.Get("Authorization")
	if len(h) > 7 && strings.EqualFold(h[:7], "bearer ") {
		return strings.TrimSpace(h[7:])
	}
	return ""
}

func tooMany(w http.ResponseWriter) {
	writeError(w, http.StatusTooManyRequests, "rate_limited", "Too many requests; slow down and try again shortly.", nil)
}

// ipLimit rate-limits unauthenticated routes per client IP.
func (a *app) ipLimit(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if !a.ipLim.allow(clientIP(r)) {
			tooMany(w)
			return
		}
		next(w, r)
	}
}

var errDeviceForbidden = errors.New("device token on a user-only route")

func unauthenticated(w http.ResponseWriter) {
	writeError(w, http.StatusUnauthorized, "unauthenticated", "Sign in again.", nil)
}

// guard authenticates the bearer token, rate-limits (per token once it is known to be real, else per IP),
// optionally requires the ADMIN role, and puts the Actor in the request context.
func (a *app) guard(allowDevice, admin bool, next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		token := bearer(r)
		var actor Actor
		var err error
		switch {
		case token == "":
			err = store.ErrUnauthenticated
		case strings.HasPrefix(token, "d_"):
			var d store.Device
			if d, err = a.d.Store.DeviceByToken(r.Context(), token); err == nil {
				if !allowDevice {
					err = errDeviceForbidden // a real device on a user-only route: 403, not 401
					break
				}
				actor = Actor{ID: d.ID, Kind: "device", Name: d.Name}
				if terr := a.d.Store.TouchDevice(r.Context(), d.ID, a.d.Now()); terr != nil {
					slog.Error("touch device", "err", terr)
				}
			}
		default:
			var u store.User
			u, err = a.d.Store.UserBySession(r.Context(), token, a.d.Now())
			actor = Actor{ID: u.ID, Kind: "user", Role: u.Role, Name: u.DisplayName}
		}

		known := err == nil || errors.Is(err, store.ErrPending) || errors.Is(err, store.ErrDisabled) || errors.Is(err, errDeviceForbidden)
		key := clientIP(r)
		lim := a.ipLim
		if known {
			key, lim = store.HashToken(token), a.tokenLim
		}
		if !lim.allow(key) {
			tooMany(w)
			return
		}

		switch {
		case errors.Is(err, store.ErrPending):
			writeError(w, http.StatusForbidden, "pending_approval", "Your account is waiting for approval.", nil)
		case errors.Is(err, store.ErrDisabled):
			writeError(w, http.StatusForbidden, "disabled", "Your account has been disabled.", nil)
		case errors.Is(err, errDeviceForbidden):
			writeError(w, http.StatusForbidden, "forbidden", "This device can read the catalogue but not change it.", nil)
		case errors.Is(err, store.ErrUnauthenticated):
			unauthenticated(w)
		case err != nil:
			internalError(w, err)
		case admin && actor.Role != "ADMIN":
			writeError(w, http.StatusForbidden, "forbidden", "Only an admin can do this.", nil)
		default:
			next(w, r.WithContext(context.WithValue(r.Context(), ctxKey{}, actor)))
		}
	}
}

func (a *app) requireUser(next http.HandlerFunc) http.HandlerFunc  { return a.guard(false, false, next) }
func (a *app) requireAdmin(next http.HandlerFunc) http.HandlerFunc { return a.guard(false, true, next) }
func (a *app) requireUserOrDevice(next http.HandlerFunc) http.HandlerFunc {
	return a.guard(true, false, next)
}

// requireDevice admits paired display devices only; a signed-in user gets 403.
func (a *app) requireDevice(next http.HandlerFunc) http.HandlerFunc {
	return a.guard(true, false, func(w http.ResponseWriter, r *http.Request) {
		if actorFrom(r).Kind != "device" {
			writeError(w, http.StatusForbidden, "forbidden", "Only a paired tablet can do this.", nil)
			return
		}
		next(w, r)
	})
}
