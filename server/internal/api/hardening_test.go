package api

import (
	"fmt"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

// guardedRoutes must match every requireUser/requireAdmin/requireDevice/requireUserOrDevice route in server.go.
var guardedRoutes = [][2]string{
	{"POST", "/api/v1/auth/logout"}, {"GET", "/api/v1/me"}, {"GET", "/api/v1/users"}, {"PATCH", "/api/v1/users/x"},
	{"POST", "/api/v1/categories"}, {"PATCH", "/api/v1/categories/x"},
	{"POST", "/api/v1/products"}, {"GET", "/api/v1/products/x"}, {"PATCH", "/api/v1/products/x"}, {"DELETE", "/api/v1/products/x"},
	{"PUT", "/api/v1/products/x/price"}, {"GET", "/api/v1/products/x/price-history"},
	{"PUT", "/api/v1/media/x"}, {"POST", "/api/v1/products/x/photos"}, {"PATCH", "/api/v1/photos/x"}, {"DELETE", "/api/v1/photos/x"},
	{"POST", "/api/v1/bulk-price/preview"}, {"POST", "/api/v1/bulk-price/apply"},
	{"POST", "/api/v1/bulk-price/x/undo"}, {"GET", "/api/v1/bulk-price/x/undo-preview"},
	{"POST", "/api/v1/devices/pairing-codes"}, {"GET", "/api/v1/devices"}, {"DELETE", "/api/v1/devices/x"},
	{"POST", "/api/v1/taps"}, {"GET", "/api/v1/stats/top-products"}, {"GET", "/api/v1/changes"},
}

func TestGuardedRoutes_RejectNoCredentials(t *testing.T) {
	srv, _, _ := newTestServer(t)
	for i, rt := range guardedRoutes {
		req, _ := http.NewRequest(rt[0], srv.URL+rt[1], strings.NewReader(`{}`))
		req.Header.Set("Idempotency-Key", "k")
		req.Header.Set("X-Forwarded-For", fmt.Sprintf("10.0.0.%d", i+1)) // own IP each: the per-IP limiter has burst 10
		resp, err := http.DefaultClient.Do(req)
		if err != nil {
			t.Fatal(err)
		}
		var b [512]byte
		n, _ := resp.Body.Read(b[:])
		resp.Body.Close()
		if resp.StatusCode != 401 || !strings.Contains(string(b[:n]), `"unauthenticated"`) {
			t.Errorf("%s %s = %d %s, want 401 unauthenticated", rt[0], rt[1], resp.StatusCode, b[:n])
		}
	}
}

func TestUnknownPathAndWrongMethod_JSON404(t *testing.T) {
	srv, _, _ := newTestServer(t)
	for _, c := range [][2]string{{"GET", "/nope"}, {"GET", "/api/v1/nope"}, {"DELETE", "/healthz"}, {"GET", "/api/v1/taps"}} {
		code, b := do(t, srv, c[0], c[1], "", "")
		if code != 404 || errCode(b) != "not_found" {
			t.Errorf("%s %s = %d %v, want 404 not_found", c[0], c[1], code, b)
		}
	}
}

func TestPatchCategory(t *testing.T) {
	srv, _, fv := newTestServer(t)
	tok := asAdmin(t, srv, fv)
	id := newCat(t, srv, tok)
	p := "/api/v1/categories/" + id
	code, b := do(t, srv, "PATCH", p, tok, `{"name_en":"Gel pens"}`)
	if code != 200 || b["name_en"] != "Gel pens" || b["id"] != id {
		t.Fatalf("patch = %d %v", code, b)
	}
	if code, b := do(t, srv, "PATCH", p, tok, `{"name_en":null}`); code != 422 || errCode(b) != "validation" {
		t.Errorf("null name_en = %d %v", code, b)
	}
	if code, b := do(t, srv, "PATCH", p, tok, `{"display_style":"GRID"}`); code != 422 || errCode(b) != "validation" {
		t.Errorf("bad display_style = %d %v", code, b)
	}
	missing := "/api/v1/categories/" + strings.Replace(id, id[:8], "00000000", 1)
	if code, b := do(t, srv, "PATCH", missing, tok, `{"name_en":"x"}`); code != 404 || errCode(b) != "not_found" {
		t.Errorf("missing = %d %v", code, b)
	}
}

func TestClientIP(t *testing.T) {
	for _, c := range []struct{ name, remote, xff, want string }{
		{"non-loopback ignores header", "203.0.113.7:5555", "1.2.3.4", "203.0.113.7"},
		{"loopback uses last entry", "127.0.0.1:5555", "9.9.9.9, 1.2.3.4", "1.2.3.4"},
		{"loopback no header", "127.0.0.1:5555", "", "127.0.0.1"},
	} {
		r := httptest.NewRequest("GET", "/", nil)
		r.RemoteAddr = c.remote
		if c.xff != "" {
			r.Header.Set("X-Forwarded-For", c.xff)
		}
		if got := clientIP(r); got != c.want {
			t.Errorf("%s: %q, want %q", c.name, got, c.want)
		}
	}
}
