package api

import (
	"context"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	"github.com/shaurya-8055/shopfront/server/internal/auth"
	"github.com/shaurya-8055/shopfront/server/internal/config"
	"github.com/shaurya-8055/shopfront/server/internal/store"
)

const testAdminEmail = "admin@example.com"

var testNow = time.Date(2026, 12, 10, 9, 0, 0, 0, time.UTC)

// fakeVerifier returns whatever identity the test sets; err makes verification fail.
type fakeVerifier struct {
	id  auth.Identity
	err error
}

func (f *fakeVerifier) Verify(context.Context, string) (auth.Identity, error) { return f.id, f.err }

// newTestServerAt lets a test move the clock by writing to *now.
func newTestServerAt(t *testing.T, now *time.Time) (*httptest.Server, *store.Store, *fakeVerifier) {
	srv, st, fv, _ := newTestServerMedia(t, now)
	return srv, st, fv
}

// newTestServerMedia also returns the server's (temporary) MEDIA_DIR.
func newTestServerMedia(t *testing.T, now *time.Time) (*httptest.Server, *store.Store, *fakeVerifier, string) {
	return newTestServerCfg(t, now, nil)
}

// newTestServerCfg is newTestServerMedia with a hook to adjust the Config (e.g. the shop's WhatsApp number).
func newTestServerCfg(t *testing.T, now *time.Time, mut func(*config.Config)) (*httptest.Server, *store.Store, *fakeVerifier, string) {
	t.Helper()
	st := store.OpenTest(t)
	dir := t.TempDir()
	fv := &fakeVerifier{}
	cfg := config.Config{AdminEmail: testAdminEmail, MediaDir: dir, PublicBaseURL: "https://shop.example.com", ShopTZ: istZone(t)}
	if mut != nil {
		mut(&cfg)
	}
	h := New(Deps{Store: st, Verifier: fv, Now: func() time.Time { return *now }, Config: cfg})
	srv := httptest.NewServer(h)
	t.Cleanup(srv.Close)
	return srv, st, fv, dir
}

func newTestServer(t *testing.T) (*httptest.Server, *store.Store, *fakeVerifier) {
	now := testNow
	return newTestServerAt(t, &now)
}

// signIn performs POST /auth/google for the given identity and returns the status and decoded body.
func signIn(t *testing.T, srv *httptest.Server, fv *fakeVerifier, id auth.Identity) (int, map[string]any) {
	t.Helper()
	fv.id = id
	return do(t, srv, "POST", "/api/v1/auth/google", "", `{"id_token":"x"}`)
}

func asAdmin(t *testing.T, srv *httptest.Server, fv *fakeVerifier) string {
	t.Helper()
	code, body := signIn(t, srv, fv, auth.Identity{Sub: "admin", Email: strings.ToUpper(testAdminEmail), Name: "Admin", EmailVerified: true})
	if code != 200 {
		t.Fatalf("admin sign-in = %d %v", code, body)
	}
	return body["session_token"].(string)
}

// asOwner signs in an owner and activates them via the store (as an admin would).
func asOwner(t *testing.T, srv *httptest.Server, st *store.Store, fv *fakeVerifier) (token, userID string) {
	t.Helper()
	signIn(t, srv, fv, auth.Identity{Sub: "owner", Email: "owner@example.com", Name: "Owner", EmailVerified: true})
	users, _ := st.ListUsers(context.Background())
	for _, u := range users {
		if u.Email == "owner@example.com" {
			userID = u.ID
		}
	}
	if _, err := st.SetUser(context.Background(), userID, "ACTIVE", ""); err != nil {
		t.Fatal(err)
	}
	code, body := signIn(t, srv, fv, fv.id)
	if code != 200 {
		t.Fatalf("owner sign-in = %d %v", code, body)
	}
	return body["session_token"].(string), userID
}

func asDevice(t *testing.T, st *store.Store) string {
	return store.CreateTestDevice(t, st, "Counter tablet")
}

// do sends a request with an optional bearer token and JSON body; returns status and the decoded JSON object.
// Writes get a fresh random Idempotency-Key.
func do(t *testing.T, srv *httptest.Server, method, path, token, body string) (int, map[string]any) {
	t.Helper()
	key := ""
	if method != "GET" {
		key = store.NewToken("k_")
	}
	return doKey(t, srv, method, path, token, body, key)
}

// doKey is do with an explicit Idempotency-Key; "" sends none.
func doKey(t *testing.T, srv *httptest.Server, method, path, token, body, key string) (int, map[string]any) {
	t.Helper()
	req, _ := http.NewRequest(method, srv.URL+path, strings.NewReader(body))
	if key != "" {
		req.Header.Set("Idempotency-Key", key)
	}
	if token != "" {
		req.Header.Set("Authorization", "Bearer "+token)
	}
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	raw, _ := io.ReadAll(resp.Body)
	var m map[string]any
	if err := json.Unmarshal(raw, &m); len(raw) > 0 && err != nil {
		t.Fatalf("non-JSON body %q", raw)
	}
	return resp.StatusCode, m
}

func errCode(m map[string]any) string {
	e, _ := m["error"].(map[string]any)
	c, _ := e["code"].(string)
	return c
}

func istZone(t *testing.T) *time.Location {
	t.Helper()
	loc, err := time.LoadLocation("Asia/Kolkata")
	if err != nil {
		t.Fatal(err)
	}
	return loc
}
