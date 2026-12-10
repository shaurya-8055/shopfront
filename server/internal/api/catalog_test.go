package api

import (
	"fmt"
	"net/http/httptest"
	"reflect"
	"testing"

	"github.com/shaurya-8055/shopfront/server/internal/store"
)

func newCat(t *testing.T, srv *httptest.Server, tok string) string {
	t.Helper()
	id := store.NewTestID()
	code, b := do(t, srv, "POST", "/api/v1/categories", tok, fmt.Sprintf(`{"id":%q,"name_en":"Pens","display_style":"TILES"}`, id))
	if code != 201 {
		t.Fatalf("create category = %d %v", code, b)
	}
	return id
}

func newProd(t *testing.T, srv *httptest.Server, tok, cat, extra string) string {
	t.Helper()
	id := store.NewTestID()
	body := fmt.Sprintf(`{"id":%q,"category_id":%q,"name_en":"Blue pen","price_paise":4900%s}`, id, cat, extra)
	if code, b := do(t, srv, "POST", "/api/v1/products", tok, body); code != 201 {
		t.Fatalf("create product = %d %v", code, b)
	}
	return id
}

func changes(t *testing.T, srv *httptest.Server, tok, query string) (int, map[string]any) {
	return do(t, srv, "GET", "/api/v1/changes"+query, tok, "")
}

func TestCreateProduct_SameIDTwice(t *testing.T) {
	srv, _, fv := newTestServer(t)
	tok := asAdmin(t, srv, fv)
	cat := newCat(t, srv, tok)
	id := newProd(t, srv, tok, cat, "")
	body := fmt.Sprintf(`{"id":%q,"category_id":%q,"name_en":"x","price_paise":1}`, id, cat)
	if code, b := do(t, srv, "POST", "/api/v1/products", tok, body); code != 409 || errCode(b) != "already_exists" {
		t.Fatalf("%d %v", code, b)
	}
	// and categories
	body = fmt.Sprintf(`{"id":%q,"name_en":"x","display_style":"TILES"}`, cat)
	if code, b := do(t, srv, "POST", "/api/v1/categories", tok, body); code != 409 || errCode(b) != "already_exists" {
		t.Fatalf("category %d %v", code, b)
	}
}

// Review focus 3: two phones create the same barcode offline.
func TestDuplicateBarcode(t *testing.T) {
	srv, _, fv := newTestServer(t)
	tok := asAdmin(t, srv, fv)
	cat := newCat(t, srv, tok)
	a := newProd(t, srv, tok, cat, `,"barcode":"8901234567890"`)
	body := fmt.Sprintf(`{"id":%q,"category_id":%q,"name_en":"B","price_paise":1,"barcode":"8901234567890"}`, store.NewTestID(), cat)
	if code, b := do(t, srv, "POST", "/api/v1/products", tok, body); code != 409 || errCode(b) != "duplicate_barcode" {
		t.Fatalf("%d %v", code, b)
	}
	if code, b := do(t, srv, "GET", "/api/v1/products/"+a, tok, ""); code != 200 || b["deleted"] != false || b["barcode"] != "8901234567890" {
		t.Fatalf("A changed: %d %v", code, b)
	}
	if code, _ := do(t, srv, "DELETE", "/api/v1/products/"+a, tok, ""); code != 204 {
		t.Fatalf("delete = %d", code)
	}
	if code, b := do(t, srv, "POST", "/api/v1/products", tok, body); code != 201 {
		t.Fatalf("after delete %d %v", code, b)
	}
}

func TestPatchProduct(t *testing.T) {
	srv, _, fv := newTestServer(t)
	tok := asAdmin(t, srv, fv)
	id := newProd(t, srv, tok, newCat(t, srv, tok), `,"mrp_paise":5000,"stock_qty":3`)
	path := "/api/v1/products/" + id

	code, b := do(t, srv, "PATCH", path, tok, `{"name_en":"  Gel pen "}`)
	if code != 200 || b["name_en"] != "Gel pen" || b["price_paise"] != 4900.0 || b["mrp_paise"] != 5000.0 || b["stock_qty"] != 3.0 {
		t.Fatalf("%d %v", code, b)
	}
	code, b = do(t, srv, "PATCH", path, tok, `{"mrp_paise":null}`)
	if code != 200 || b["mrp_paise"] != nil || b["name_en"] != "Gel pen" {
		t.Fatalf("null clear: %d %v", code, b)
	}
	if _, ok := b["mrp_paise"]; !ok {
		t.Fatal("cleared field must be present as null")
	}
	for _, bad := range []string{`{"name_en":null}`, `{}`, `{"nmae_en":"x"}`, `{"seq":9}`, `{"price_paise":null}`} {
		if code, b := do(t, srv, "PATCH", path, tok, bad); code != 422 || errCode(b) != "validation" {
			t.Fatalf("%s -> %d %v", bad, code, b)
		}
	}
}

func TestPatchProduct_RejectsPrice(t *testing.T) {
	srv, _, fv := newTestServer(t)
	tok := asAdmin(t, srv, fv)
	id := newProd(t, srv, tok, newCat(t, srv, tok), "")
	code, b := do(t, srv, "PATCH", "/api/v1/products/"+id, tok, `{"price_paise":100}`)
	e, _ := b["error"].(map[string]any)
	if code != 422 || errCode(b) != "validation" || e["message"] != "use PUT /price" {
		t.Fatalf("%d %v", code, b)
	}
	if _, g := do(t, srv, "GET", "/api/v1/products/"+id, tok, ""); g["price_paise"] != 4900.0 {
		t.Fatalf("price changed: %v", g)
	}
}

func TestPatchDeleted_And_Missing(t *testing.T) {
	srv, _, fv := newTestServer(t)
	tok := asAdmin(t, srv, fv)
	id := newProd(t, srv, tok, newCat(t, srv, tok), "")
	do(t, srv, "DELETE", "/api/v1/products/"+id, tok, "")
	path := "/api/v1/products/" + id
	if code, b := do(t, srv, "PATCH", path, tok, `{"name_en":"x"}`); code != 410 || errCode(b) != "deleted" {
		t.Fatalf("patch %d %v", code, b)
	}
	if code, b := do(t, srv, "DELETE", path, tok, ""); code != 410 || errCode(b) != "deleted" {
		t.Fatalf("delete %d %v", code, b)
	}
	if code, b := do(t, srv, "GET", path, tok, ""); code != 200 || b["deleted"] != true {
		t.Fatalf("get deleted %d %v", code, b)
	}
	missing := "/api/v1/products/" + store.NewTestID()
	for _, m := range []string{"PATCH", "DELETE", "GET"} {
		if code, b := do(t, srv, m, missing, tok, `{"name_en":"x"}`); code != 404 || errCode(b) != "not_found" {
			t.Fatalf("%s missing %d %v", m, code, b)
		}
	}
}

func TestCreateValidation(t *testing.T) {
	srv, _, fv := newTestServer(t)
	tok := asAdmin(t, srv, fv)
	cat := newCat(t, srv, tok)
	id := store.NewTestID()
	for name, body := range map[string]string{
		"bad id":         `{"id":"nope","category_id":"` + cat + `","name_en":"x","price_paise":1}`,
		"no price":       `{"id":"` + id + `","category_id":"` + cat + `","name_en":"x"}`,
		"blank name":     `{"id":"` + id + `","category_id":"` + cat + `","name_en":"  ","price_paise":1}`,
		"negative price": `{"id":"` + id + `","category_id":"` + cat + `","name_en":"x","price_paise":-1}`,
		"missing cat":    `{"id":"` + id + `","category_id":"` + store.NewTestID() + `","name_en":"x","price_paise":1}`,
		"bad unit":       `{"id":"` + id + `","category_id":"` + cat + `","name_en":"x","price_paise":1,"unit":"BOX"}`,
		"empty barcode":  `{"id":"` + id + `","category_id":"` + cat + `","name_en":"x","price_paise":1,"barcode":""}`,
		"negative stock": `{"id":"` + id + `","category_id":"` + cat + `","name_en":"x","price_paise":1,"stock_qty":-1}`,
		"unknown field":  `{"id":"` + id + `","category_id":"` + cat + `","name_en":"x","price_paise":1,"colour":"red"}`,
		"not an object":  `[]`,
	} {
		if code, b := do(t, srv, "POST", "/api/v1/products", tok, body); code != 422 || errCode(b) != "validation" {
			t.Errorf("%s -> %d %v", name, code, b)
		}
	}
	if code, b := do(t, srv, "POST", "/api/v1/categories", tok, `{"id":"`+id+`","name_en":"x","display_style":"GRID"}`); code != 422 {
		t.Errorf("bad style -> %d %v", code, b)
	}
}

func TestDeviceCanReadChangesButNotWrite(t *testing.T) {
	srv, st, fv := newTestServer(t)
	tok := asAdmin(t, srv, fv)
	cat := newCat(t, srv, tok)
	dev := asDevice(t, st)
	if code, _ := changes(t, srv, dev, ""); code != 200 {
		t.Fatalf("changes = %d", code)
	}
	body := fmt.Sprintf(`{"id":%q,"category_id":%q,"name_en":"x","price_paise":1}`, store.NewTestID(), cat)
	for _, c := range [][3]string{
		{"POST", "/api/v1/products", body}, {"POST", "/api/v1/categories", `{}`},
		{"PATCH", "/api/v1/categories/" + cat, `{"name_en":"y"}`}, {"DELETE", "/api/v1/products/" + store.NewTestID(), ""},
		{"GET", "/api/v1/products/" + store.NewTestID(), ""},
	} {
		if code, b := do(t, srv, c[0], c[1], dev, c[2]); code != 403 || errCode(b) != "forbidden" {
			t.Fatalf("%s %s = %d %v", c[0], c[1], code, b)
		}
	}
	if code, _ := do(t, srv, "POST", "/api/v1/products", "d_unknown", body); code != 401 {
		t.Fatalf("unknown device token = %d", code)
	}
	if code, _ := do(t, srv, "POST", "/api/v1/products", "", body); code != 401 {
		t.Fatalf("no token = %d", code)
	}
}

func TestChangesFeed(t *testing.T) {
	srv, _, fv := newTestServer(t)
	tok := asAdmin(t, srv, fv)
	cat := newCat(t, srv, tok)
	id := newProd(t, srv, tok, cat, `,"name_hi":"नीला पेन"`)

	code, b := changes(t, srv, tok, "?since=0&limit=1")
	if code != 200 || b["has_more"] != true || b["next"] != 1.0 {
		t.Fatalf("%d %v", code, b)
	}
	code, b = changes(t, srv, tok, "?since=1")
	list := b["changes"].([]any)
	first := list[0].(map[string]any)
	if code != 200 || len(list) != 1 || b["has_more"] != false || first["kind"] != "product" || first["seq"] != 2.0 {
		t.Fatalf("%d %v", code, b)
	}
	data := first["data"].(map[string]any) // embedded as an object, not a string
	_, got := do(t, srv, "GET", "/api/v1/products/"+id, tok, "")
	if !reflect.DeepEqual(data, got) {
		t.Fatalf("feed row differs from GET:\n%v\n%v", data, got)
	}
	if data["name_hi"] != "नीला पेन" || data["updated_by_name"] != "Admin" {
		t.Fatalf("%v", data)
	}
	// tombstone after the cursor (review focus 4)
	do(t, srv, "DELETE", "/api/v1/products/"+id, tok, "")
	_, b = changes(t, srv, tok, "?since=2")
	data = b["changes"].([]any)[0].(map[string]any)["data"].(map[string]any)
	if data["id"] != id || data["deleted"] != true {
		t.Fatalf("%v", data)
	}
}

func TestChanges_QueryValidation(t *testing.T) {
	srv, _, fv := newTestServer(t)
	tok := asAdmin(t, srv, fv)
	for _, q := range []string{"?since=-1", "?since=abc", "?limit=0", "?limit=x"} {
		if code, b := changes(t, srv, tok, q); code != 422 || errCode(b) != "validation" {
			t.Errorf("%s -> %d %v", q, code, b)
		}
	}
}

func TestChanges_LimitClamped(t *testing.T) {
	srv, st, fv := newTestServer(t)
	tok := asAdmin(t, srv, fv)
	for i := 0; i < 1001; i++ {
		c := store.Category{ID: store.NewTestID(), NameEN: "c", DisplayStyle: "TILES"}
		if _, err := st.CreateCategory(t.Context(), store.Actor{ID: "u"}, c); err != nil {
			t.Fatal(err)
		}
	}
	code, b := changes(t, srv, tok, "?limit=5000")
	if code != 200 || len(b["changes"].([]any)) != 1000 || b["has_more"] != true {
		t.Fatalf("%d len=%d has_more=%v", code, len(b["changes"].([]any)), b["has_more"])
	}
}
