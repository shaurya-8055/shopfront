package api

import (
	"context"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"reflect"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"

	"github.com/shaurya-8055/shopfront/server/internal/store"
)

// writeServer serves POST /w behind guard -> idempotent -> h, on the same store as srv
// (so tokens from asAdmin/asOwner work), for tests that need a handler with controlled behaviour.
func writeServer(t *testing.T, srv *httptest.Server, st *store.Store, h http.HandlerFunc) *httptest.Server {
	t.Helper()
	a := &app{d: Deps{Store: st, Now: func() time.Time { return testNow }}, ipLim: newLimiter(1000, 1000), tokenLim: newLimiter(1000, 1000)}
	mux := http.NewServeMux()
	mux.HandleFunc("POST /w", a.requireUser(a.idempotent(h)))
	ws := httptest.NewServer(mux)
	t.Cleanup(ws.Close)
	return ws
}

func seqHandler(t *testing.T, st *store.Store) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		writeJSON(w, http.StatusCreated, map[string]any{"seq": store.NextSeqForTest(t, st)})
	}
}

func rawPost(t *testing.T, srv *httptest.Server, token, key string) (int, string) {
	t.Helper()
	req, _ := http.NewRequest("POST", srv.URL+"/w", strings.NewReader("{}"))
	req.Header.Set("Authorization", "Bearer "+token)
	req.Header.Set("Idempotency-Key", key)
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Error(err) // may run in a goroutine
		return 0, ""
	}
	defer resp.Body.Close()
	raw, _ := io.ReadAll(resp.Body)
	return resp.StatusCode, string(raw)
}

func TestIdempotency_Replay(t *testing.T) {
	srv, st, fv := newTestServer(t)
	tok := asAdmin(t, srv, fv)
	body := fmt.Sprintf(`{"id":%q,"name_en":"Pens","display_style":"TILES"}`, store.NewTestID())
	before := store.NextSeqForTest(t, st) // reads the counter by advancing it once

	c1, b1 := doKey(t, srv, "POST", "/api/v1/categories", tok, body, "k1")
	c2, b2 := doKey(t, srv, "POST", "/api/v1/categories", tok, body, "k1")
	if c1 != 201 || c2 != 201 || !reflect.DeepEqual(b1, b2) {
		t.Fatalf("replay differs: %d %v vs %d %v", c1, b1, c2, b2)
	}
	if after := store.NextSeqForTest(t, st); after != before+2 { // +1 for the single applied write, +1 for this read
		t.Fatalf("seq advanced %d, want exactly 1 applied write", after-before-1)
	}
}

func TestIdempotency_MissingKey(t *testing.T) {
	srv, _, fv := newTestServer(t)
	admin := asAdmin(t, srv, fv)
	code, body := doKey(t, srv, "PATCH", "/api/v1/users/x", admin, `{"status":"ACTIVE"}`, "")
	if code != 422 || errCode(body) != "validation" {
		t.Fatalf("= %d %v", code, body)
	}
	code, body = doKey(t, srv, "PATCH", "/api/v1/users/x", admin, `{}`, strings.Repeat("k", 201))
	if code != 422 || errCode(body) != "validation" {
		t.Fatalf("long key = %d %v", code, body)
	}
}

func TestIdempotency_PerActor(t *testing.T) {
	srv, st, fv := newTestServer(t)
	admin := asAdmin(t, srv, fv)
	owner, _ := asOwner(t, srv, st, fv)
	ws := writeServer(t, srv, st, seqHandler(t, st))
	_, b1 := rawPost(t, ws, admin, "same")
	_, b2 := rawPost(t, ws, owner, "same")
	if b1 == b2 {
		t.Fatalf("second actor got the first actor's replay: %q", b2)
	}
}

func TestIdempotency_ErrorsAreStoredToo(t *testing.T) {
	srv, st, fv := newTestServer(t)
	tok := asAdmin(t, srv, fv)
	var calls atomic.Int32
	ws := writeServer(t, srv, st, func(w http.ResponseWriter, r *http.Request) {
		if calls.Add(1) == 1 {
			writeError(w, 409, "already_exists", "exists", nil)
			return
		}
		writeJSON(w, 200, map[string]any{"ok": true})
	})
	c1, b1 := rawPost(t, ws, tok, "k")
	c2, b2 := rawPost(t, ws, tok, "k")
	if c1 != 409 || c2 != 409 || b1 != b2 || calls.Load() != 1 {
		t.Fatalf("%d %q then %d %q, handler calls %d", c1, b1, c2, b2, calls.Load())
	}
}

func TestIdempotency_5xxNotStored(t *testing.T) {
	srv, st, fv := newTestServer(t)
	tok := asAdmin(t, srv, fv)
	var calls atomic.Int32
	ws := writeServer(t, srv, st, func(w http.ResponseWriter, r *http.Request) {
		if calls.Add(1) == 1 {
			writeError(w, 500, "internal", "boom", nil)
			return
		}
		writeJSON(w, 200, map[string]any{"ok": true})
	})
	rawPost(t, ws, tok, "k")
	if c, _ := rawPost(t, ws, tok, "k"); c != 200 {
		t.Fatalf("retry after 5xx = %d, want 200", c)
	}
}

func TestIdempotency_ConcurrentDuplicatesRunOnce(t *testing.T) {
	srv, st, fv := newTestServer(t)
	tok := asAdmin(t, srv, fv)
	var calls atomic.Int32
	ws := writeServer(t, srv, st, func(w http.ResponseWriter, r *http.Request) {
		calls.Add(1)
		time.Sleep(150 * time.Millisecond)
		writeJSON(w, 201, map[string]any{"ok": true})
	})
	var wg sync.WaitGroup
	for i := 0; i < 2; i++ {
		wg.Add(1)
		go func() { defer wg.Done(); rawPost(t, ws, tok, "k") }()
	}
	wg.Wait()
	if calls.Load() != 1 {
		t.Fatalf("handler ran %d times, want 1", calls.Load())
	}
}

func TestIdempotency_Purge(t *testing.T) {
	st := store.OpenTest(t)
	ctx := t.Context()
	old := testNow.Add(-31 * 24 * time.Hour)
	if err := st.IdemPut(ctx, "a", "old", 200, []byte("{}"), old); err != nil {
		t.Fatal(err)
	}
	if err := st.IdemPut(ctx, "a", "new", 200, []byte("{}"), testNow); err != nil {
		t.Fatal(err)
	}
	n, err := st.IdemPurge(ctx, testNow.Add(-30*24*time.Hour))
	if err != nil || n != 1 {
		t.Fatalf("purged %d, %v", n, err)
	}
	if _, _, ok, _ := st.IdemGet(ctx, "a", "old"); ok {
		t.Fatal("old row survived")
	}
	if _, _, ok, _ := st.IdemGet(ctx, "a", "new"); !ok {
		t.Fatal("new row was purged")
	}
}

// The client gave up (request context cancelled) after the write committed: the key must still be stored.
func TestIdempotency_StoredWhenClientDisconnects(t *testing.T) {
	srv, st, fv := newTestServer(t)
	tok := asAdmin(t, srv, fv)
	a := &app{d: Deps{Store: st, Now: func() time.Time { return testNow }}, ipLim: newLimiter(1000, 1000), tokenLim: newLimiter(1000, 1000)}
	var cancel context.CancelFunc
	h := a.idempotent(func(w http.ResponseWriter, r *http.Request) {
		seqHandler(t, st)(w, r)
		cancel() // the client hangs up right after the write commits
	})
	mux := http.NewServeMux()
	mux.HandleFunc("POST /w", a.requireUser(func(w http.ResponseWriter, r *http.Request) {
		var ctx context.Context
		ctx, cancel = context.WithCancel(r.Context())
		h(w, r.WithContext(ctx))
	}))
	ws := httptest.NewServer(mux)
	t.Cleanup(ws.Close)

	_, b1 := rawPost(t, ws, tok, "k")
	if _, _, ok, _ := st.IdemGet(t.Context(), actorIDFor(t, st, srv, tok), "k"); !ok {
		t.Fatal("key not stored after the client disconnected")
	}
	if _, b2 := rawPost(t, ws, tok, "k"); b2 != b1 {
		t.Fatalf("retry = %q, want replay of %q", b2, b1)
	}
}

func actorIDFor(t *testing.T, st *store.Store, srv *httptest.Server, tok string) string {
	t.Helper()
	_, me := do(t, srv, "GET", "/api/v1/me", tok, "")
	id, _ := me["id"].(string)
	if id == "" {
		t.Fatalf("no id in /me: %v", me)
	}
	return id
}
