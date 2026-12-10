package api

import (
	"bytes"
	"context"
	"log/slog"
	"net/http"
	"sync"
)

const maxIdemKeyLen = 200

// keyLocks serialises requests sharing an (actor, key) so a duplicate waits for the first and then replays it.
// ponytail: in-memory per-key lock, one process; use a DB claim row if we ever run two
type keyLocks struct {
	mu sync.Mutex
	m  map[string]*keyLock
}

type keyLock struct {
	mu   sync.Mutex
	refs int
}

func (k *keyLocks) lock(key string) (unlock func()) {
	k.mu.Lock()
	if k.m == nil {
		k.m = map[string]*keyLock{}
	}
	l := k.m[key]
	if l == nil {
		l = &keyLock{}
		k.m[key] = l
	}
	l.refs++
	k.mu.Unlock()
	l.mu.Lock()
	return func() {
		l.mu.Unlock()
		k.mu.Lock()
		if l.refs--; l.refs == 0 {
			delete(k.m, key)
		}
		k.mu.Unlock()
	}
}

// recorder captures the handler's response so it can be stored and then sent.
type recorder struct {
	header http.Header
	status int
	body   bytes.Buffer
	skip   bool // set by noStore: do not record this response
	real   http.ResponseWriter
}

// noStore tells idempotent not to record the response being written, so a retry runs the handler again.
func noStore(w http.ResponseWriter) {
	if r, ok := w.(*recorder); ok {
		r.skip = true
	}
}

// Unwrap lets http.ResponseController reach the real connection (e.g. to extend a read deadline).
func (r *recorder) Unwrap() http.ResponseWriter { return r.real }

func (r *recorder) Header() http.Header         { return r.header }
func (r *recorder) WriteHeader(status int)      { r.status = status }
func (r *recorder) Write(p []byte) (int, error) { return r.body.Write(p) }

// idempotent makes a write replay-safe: the first response (status < 500) for an actor's Idempotency-Key is
// stored for 30 days and sent again, byte for byte, on every retry. Wrap it inside guard (it needs the actor).
func (a *app) idempotent(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		key := r.Header.Get("Idempotency-Key")
		if key == "" {
			writeError(w, http.StatusUnprocessableEntity, "validation", "Idempotency-Key required", nil)
			return
		}
		if len(key) > maxIdemKeyLen {
			writeError(w, http.StatusUnprocessableEntity, "validation", "Idempotency-Key too long", nil)
			return
		}
		actor := actorFrom(r).ID
		defer a.idemLocks.lock(actor + "\x00" + key)()

		status, body, ok, err := a.d.Store.IdemGet(r.Context(), actor, key)
		if err != nil {
			internalError(w, err)
			return
		}
		if !ok {
			rec := &recorder{header: http.Header{}, status: http.StatusOK, real: w}
			next(rec, r)
			status, body = rec.status, rec.body.Bytes()
			if status < 500 && !rec.skip {
				// WithoutCancel: a client that timed out and hung up must still get its key recorded, or its retry applies twice.
				// ponytail: write and idempotency record are two transactions; a crash between them can double-apply one retry; move IdemPut into the handler's tx if that ever bites
				if err := a.d.Store.IdemPut(context.WithoutCancel(r.Context()), actor, key, status, body, a.d.Now()); err != nil {
					slog.Error("store idempotency key", "err", err)
				}
			}
		}
		w.Header().Set("Content-Type", "application/json")
		w.WriteHeader(status)
		w.Write(body)
	}
}
