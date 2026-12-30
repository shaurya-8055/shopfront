package api

import (
	"encoding/json"
	"io"
	"net/http"
	"strings"
	"testing"

	"github.com/shaurya-8055/shopfront/server/internal/store"
)

// listBannersJSON reads GET /banners, which is an array, so `do` (objects only) cannot.
func listBannersJSON(t *testing.T, url, token string) []map[string]any {
	t.Helper()
	req, _ := http.NewRequest("GET", url+"/api/v1/banners", nil)
	req.Header.Set("Authorization", "Bearer "+token)
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	raw, _ := io.ReadAll(resp.Body)
	var out []map[string]any
	if err := json.Unmarshal(raw, &out); resp.StatusCode != 200 || err != nil || out == nil {
		t.Fatalf("list = %d %s", resp.StatusCode, raw)
	}
	return out
}

func errField(m map[string]any) string {
	e, _ := m["error"].(map[string]any)
	f, _ := e["field"].(string)
	return f
}

func TestBanners_Auth(t *testing.T) {
	srv, st, fv := newTestServer(t)
	owner, _ := asOwner(t, srv, st, fv)
	for _, r := range []struct{ method, path string }{
		{"GET", "/api/v1/banners"},
		{"POST", "/api/v1/banners"},
		{"PATCH", "/api/v1/banners/x"},
		{"DELETE", "/api/v1/banners/x"},
	} {
		if code, b := do(t, srv, r.method, r.path, "", `{}`); code != 401 {
			t.Errorf("%s %s no token = %d %v", r.method, r.path, code, b)
		}
		if code, b := do(t, srv, r.method, r.path, owner, `{}`); code != 403 {
			t.Errorf("%s %s owner = %d %v", r.method, r.path, code, b)
		}
	}
}

func TestBanners_CRUD(t *testing.T) {
	now := testNow
	srv, _, fv, _ := newTestServerMedia(t, &now)
	tok := asAdmin(t, srv, fv)
	img := fixture(t)
	if code, b := do(t, srv, "PUT", "/api/v1/media/"+sha(img), tok, string(img)); code != 201 {
		t.Fatalf("media %d %v", code, b)
	}
	cat := store.NewTestID()
	if code, b := do(t, srv, "POST", "/api/v1/categories", tok, `{"id":"`+cat+`","name_en":"Bottles","display_style":"TILES"}`); code != 201 {
		t.Fatalf("category %d %v", code, b)
	}

	code, b := do(t, srv, "POST", "/api/v1/banners", tok, `{"sha":"`+sha(img)+`","title":"Sale","link_kind":"CATEGORY","link_id":"`+cat+`"}`)
	if code != 201 || b["link_label"] != "Bottles" || b["active"] != true {
		t.Fatalf("create %d %v", code, b)
	}
	path := "/api/v1/banners/" + b["id"].(string)
	if list := listBannersJSON(t, srv.URL, tok); len(list) != 1 || list[0]["id"] != b["id"] {
		t.Fatalf("list %v", list)
	}
	if code, b := do(t, srv, "PATCH", path, tok, `{"active":false,"position":0,"title":"Old","link_kind":"NONE"}`); code != 200 ||
		b["active"] != false || b["title"] != "Old" || b["link_id"] != nil {
		t.Fatalf("patch %d %v", code, b)
	}
	if code, b := do(t, srv, "PATCH", "/api/v1/banners/nope", tok, `{"active":false}`); code != 404 {
		t.Fatalf("patch unknown %d %v", code, b)
	}
	if code, b := do(t, srv, "DELETE", path, tok, ""); code != 204 {
		t.Fatalf("delete %d %v", code, b)
	}
	if list := listBannersJSON(t, srv.URL, tok); len(list) != 0 {
		t.Fatalf("list after delete %v", list)
	}
}

func TestBanners_Validation(t *testing.T) {
	now := testNow
	srv, _, fv, _ := newTestServerMedia(t, &now)
	tok := asAdmin(t, srv, fv)
	img := fixture(t)
	do(t, srv, "PUT", "/api/v1/media/"+sha(img), tok, string(img))
	body := func(sha, title, kind, id string) string {
		return `{"sha":"` + sha + `","title":"` + title + `","link_kind":"` + kind + `"` + id + `}`
	}
	for _, c := range []struct{ name, body, field string }{
		{"file missing", body(strings.Repeat("0", 64), "", "NONE", ""), "sha"},
		{"malformed sha", body("../x", "", "NONE", ""), "sha"},
		{"long title", body(sha(img), strings.Repeat("a", 81), "NONE", ""), "title"},
		{"bad kind", body(sha(img), "", "URL", ""), "link_kind"},
		{"unknown product", body(sha(img), "", "PRODUCT", `,"link_id":"`+store.NewTestID()+`"`), "link_id"},
	} {
		if code, b := do(t, srv, "POST", "/api/v1/banners", tok, c.body); code != 422 || errField(b) != c.field {
			t.Errorf("%s: %d %v", c.name, code, b)
		}
	}
	for i := range 10 {
		if code, b := do(t, srv, "POST", "/api/v1/banners", tok, body(sha(img), "", "NONE", "")); code != 201 {
			t.Fatalf("banner %d: %d %v", i, code, b)
		}
	}
	code, b := do(t, srv, "POST", "/api/v1/banners", tok, body(sha(img), "", "NONE", ""))
	e, _ := b["error"].(map[string]any)
	if code != 409 || e["message"] != "At most 10 posters can be on at once. Turn one off first." {
		t.Fatalf("11th: %d %v", code, b)
	}
}

func TestBanners_Idempotent(t *testing.T) {
	now := testNow
	srv, _, fv, _ := newTestServerMedia(t, &now)
	tok := asAdmin(t, srv, fv)
	img := fixture(t)
	do(t, srv, "PUT", "/api/v1/media/"+sha(img), tok, string(img))
	body := `{"sha":"` + sha(img) + `","title":"","link_kind":"NONE"}`
	_, first := doKey(t, srv, "POST", "/api/v1/banners", tok, body, "k1")
	code, second := doKey(t, srv, "POST", "/api/v1/banners", tok, body, "k1")
	if code != 201 || first["id"] == nil || second["id"] != first["id"] {
		t.Fatalf("%d %v %v", code, first, second)
	}
	if list := listBannersJSON(t, srv.URL, tok); len(list) != 1 {
		t.Fatalf("%d banners", len(list))
	}
}
