package api

import (
	"context"
	"testing"
	"time"

	"github.com/shaurya-8055/shopfront/server/internal/auth"
)

func TestGoogleSignIn_FirstAdminActive(t *testing.T) {
	srv, _, fv := newTestServer(t)
	code, body := signIn(t, srv, fv, auth.Identity{Sub: "a", Email: "ADMIN@Example.com", Name: "A", EmailVerified: true})
	u, _ := body["user"].(map[string]any)
	if code != 200 || body["session_token"] == "" || u["role"] != "ADMIN" || u["status"] != "ACTIVE" {
		t.Fatalf("%d %v", code, body)
	}
}

func TestGoogleSignIn_OtherUserPending(t *testing.T) {
	srv, st, fv := newTestServer(t)
	code, body := signIn(t, srv, fv, auth.Identity{Sub: "o", Email: "o@example.com", EmailVerified: true})
	if code != 403 || errCode(body) != "pending_approval" || body["session_token"] != nil {
		t.Fatalf("%d %v", code, body)
	}
	users, _ := st.ListUsers(context.Background())
	if len(users) != 1 || users[0].Status != "PENDING" || users[0].Role != "OWNER" {
		t.Fatalf("users = %+v", users)
	}
}

func TestGoogleSignIn_UnverifiedEmail(t *testing.T) {
	srv, st, fv := newTestServer(t)
	code, body := signIn(t, srv, fv, auth.Identity{Sub: "o", Email: "o@example.com"})
	if code != 401 || errCode(body) != "unauthenticated" {
		t.Fatalf("%d %v", code, body)
	}
	if users, _ := st.ListUsers(context.Background()); len(users) != 0 {
		t.Fatal("user row created for unverified email")
	}
}

func TestDisabledUserRefused(t *testing.T) {
	srv, st, fv := newTestServer(t)
	admin := asAdmin(t, srv, fv)
	owner, id := asOwner(t, srv, st, fv)
	if code, _ := do(t, srv, "GET", "/api/v1/me", owner, ""); code != 200 {
		t.Fatalf("me = %d", code)
	}
	if code, b := do(t, srv, "PATCH", "/api/v1/users/"+id, admin, `{"status":"DISABLED"}`); code != 200 {
		t.Fatalf("patch = %d %v", code, b)
	}
	code, body := do(t, srv, "GET", "/api/v1/me", owner, "")
	if code != 403 || errCode(body) != "disabled" {
		t.Fatalf("%d %v", code, body)
	}
}

func TestSessionExpiry(t *testing.T) {
	now := testNow
	srv, _, fv := newTestServerAt(t, &now)
	tok := asAdmin(t, srv, fv)
	now = now.Add(91 * 24 * time.Hour)
	if code, _ := do(t, srv, "GET", "/api/v1/me", tok, ""); code != 401 {
		t.Fatalf("code = %d", code)
	}
}

func TestLogout(t *testing.T) {
	srv, _, fv := newTestServer(t)
	tok := asAdmin(t, srv, fv)
	if code, _ := do(t, srv, "POST", "/api/v1/auth/logout", tok, ""); code != 204 {
		t.Fatalf("logout = %d", code)
	}
	if code, _ := do(t, srv, "GET", "/api/v1/me", tok, ""); code != 401 {
		t.Fatalf("code = %d", code)
	}
}

func TestAdminCannotDisableSelf(t *testing.T) {
	srv, st, fv := newTestServer(t)
	tok := asAdmin(t, srv, fv)
	users, _ := st.ListUsers(context.Background())
	for _, patch := range []string{`{"status":"DISABLED"}`, `{"status":"PENDING"}`, `{"role":"OWNER"}`} {
		code, body := do(t, srv, "PATCH", "/api/v1/users/"+users[0].ID, tok, patch)
		if code != 422 || errCode(body) != "validation" {
			t.Fatalf("%s: %d %v", patch, code, body)
		}
	}
}

func TestAdminPatchUser(t *testing.T) {
	srv, st, fv := newTestServer(t)
	admin := asAdmin(t, srv, fv)
	signIn(t, srv, fv, auth.Identity{Sub: "o", Email: "o@example.com", EmailVerified: true})
	users, _ := st.ListUsers(context.Background())
	id := users[1].ID
	if code, b := do(t, srv, "PATCH", "/api/v1/users/"+id, admin, `{"status":"BOGUS"}`); code != 422 {
		t.Fatalf("bad enum = %d %v", code, b)
	}
	if code, _ := do(t, srv, "PATCH", "/api/v1/users/nope", admin, `{"status":"ACTIVE"}`); code != 404 {
		t.Fatalf("unknown id = %d", code)
	}
	code, b := do(t, srv, "PATCH", "/api/v1/users/"+id, admin, `{"status":"ACTIVE"}`)
	if u, _ := b["user"].(map[string]any); code != 200 || u["status"] != "ACTIVE" {
		t.Fatalf("%d %v", code, b)
	}
}

func TestOwnerCannotCallAdmin(t *testing.T) {
	srv, st, fv := newTestServer(t)
	owner, _ := asOwner(t, srv, st, fv)
	code, body := do(t, srv, "GET", "/api/v1/users", owner, "")
	if code != 403 || errCode(body) != "forbidden" {
		t.Fatalf("%d %v", code, body)
	}
}

func TestNoToken(t *testing.T) {
	srv, st, _ := newTestServer(t)
	if code, body := do(t, srv, "GET", "/api/v1/changes", "", ""); code != 401 || errCode(body) != "unauthenticated" {
		t.Fatalf("%d %v", code, body)
	}
	if code, _ := do(t, srv, "GET", "/api/v1/changes", "s_garbage", ""); code != 401 {
		t.Fatalf("garbage = %d", code)
	}
	if code, _ := do(t, srv, "GET", "/api/v1/changes", asDevice(t, st), ""); code != 200 {
		t.Fatalf("device = %d", code)
	}
}

func TestDeviceCannotUseUserRoutes(t *testing.T) {
	srv, st, _ := newTestServer(t)
	if code, _ := do(t, srv, "GET", "/api/v1/me", asDevice(t, st), ""); code != 401 {
		t.Fatalf("code = %d", code)
	}
}

func TestRateLimit(t *testing.T) {
	srv, _, fv := newTestServer(t)
	tok := asAdmin(t, srv, fv)
	var code int
	var body map[string]any
	for i := 0; i < 121; i++ {
		code, body = do(t, srv, "GET", "/api/v1/me", tok, "")
	}
	if code != 429 || errCode(body) != "rate_limited" {
		t.Fatalf("%d %v", code, body)
	}
}
