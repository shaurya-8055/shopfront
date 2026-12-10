package api

import (
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"testing"
)

// doArray is do for endpoints whose body is a top-level JSON array.
func doArray(t *testing.T, srv *httptest.Server, path, token string) (int, []map[string]any) {
	t.Helper()
	req, _ := http.NewRequest("GET", srv.URL+path, nil)
	req.Header.Set("Authorization", "Bearer "+token)
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	var rows []map[string]any
	json.NewDecoder(resp.Body).Decode(&rows)
	return resp.StatusCode, rows
}

func TestPrice_StaleBase409(t *testing.T) {
	srv, st, fv := newTestServer(t)
	shaurya := asAdmin(t, srv, fv)
	papa, _ := asOwner(t, srv, st, fv)
	id := newProd(t, srv, shaurya, newCat(t, srv, shaurya), "")
	path := "/api/v1/products/" + id + "/price"

	if code, b := do(t, srv, "PUT", path, papa, `{"price_paise":5500,"base_price_paise":4900}`); code != 200 || b["price_paise"] != 5500.0 {
		t.Fatalf("%d %v", code, b)
	}
	_, before := changes(t, srv, shaurya, "")
	code, b := do(t, srv, "PUT", path, shaurya, `{"price_paise":6000,"base_price_paise":4900}`)
	e, _ := b["error"].(map[string]any)
	if code != 409 || errCode(b) != "price_conflict" || e["current_price_paise"] != 5500.0 || e["changed_by"] != "Owner" || e["changed_at"] == "" || e["message"] == "" {
		t.Fatalf("%d %v", code, b)
	}
	if _, g := do(t, srv, "GET", "/api/v1/products/"+id, shaurya, ""); g["price_paise"] != 5500.0 {
		t.Fatalf("price changed: %v", g)
	}
	if _, after := changes(t, srv, shaurya, ""); after["next"] != before["next"] {
		t.Fatalf("seq moved on conflict: %v -> %v", before, after)
	}
}

func TestPrice_ValidationAndAuth(t *testing.T) {
	srv, st, fv := newTestServer(t)
	tok := asAdmin(t, srv, fv)
	id := newProd(t, srv, tok, newCat(t, srv, tok), "")
	path := "/api/v1/products/" + id + "/price"
	for _, body := range []string{`{"price_paise":5500}`, `{"base_price_paise":4900}`, `{"price_paise":-1,"base_price_paise":4900}`,
		`{"price_paise":100000001,"base_price_paise":4900}`, `{"price_paise":5500,"base_price_paise":4900,"x":1}`, `{"price_paise":null,"base_price_paise":4900}`} {
		if code, b := do(t, srv, "PUT", path, tok, body); code != 422 || errCode(b) != "validation" {
			t.Errorf("%s: %d %v", body, code, b)
		}
	}
	if code, b := do(t, srv, "PUT", "/api/v1/products/"+id+"/price", "", `{"price_paise":1,"base_price_paise":4900}`); code != 401 {
		t.Errorf("no creds: %d %v", code, b)
	}
	dev := asDevice(t, st)
	if code, b := do(t, srv, "PUT", path, dev, `{"price_paise":5500,"base_price_paise":4900}`); code != 403 {
		t.Errorf("device PUT: %d %v", code, b)
	}
	if code, b := do(t, srv, "GET", path[:len(path)-6]+"/price-history", dev, ""); code != 403 {
		t.Errorf("device history: %d %v", code, b)
	}
	if _, g := do(t, srv, "GET", "/api/v1/products/"+id, tok, ""); g["price_paise"] != 4900.0 {
		t.Fatalf("price changed: %v", g)
	}
	if code, b := do(t, srv, "PUT", "/api/v1/products/"+id+"x/price", tok, `{"price_paise":1,"base_price_paise":1}`); code != 404 {
		t.Errorf("missing: %d %v", code, b)
	}
}

func TestPrice_DeletedAndHistory(t *testing.T) {
	srv, _, fv := newTestServer(t)
	tok := asAdmin(t, srv, fv)
	id := newProd(t, srv, tok, newCat(t, srv, tok), "")
	do(t, srv, "PUT", "/api/v1/products/"+id+"/price", tok, `{"price_paise":5500,"base_price_paise":4900}`)
	if code, _ := do(t, srv, "DELETE", "/api/v1/products/"+id, tok, ""); code != 204 {
		t.Fatal(code)
	}
	if code, b := do(t, srv, "PUT", "/api/v1/products/"+id+"/price", tok, `{"price_paise":6000,"base_price_paise":5500}`); code != 410 || errCode(b) != "deleted" {
		t.Fatalf("%d %v", code, b)
	}
	// history of a deleted product is still readable: a top-level array, newest first
	req := fmt.Sprintf("/api/v1/products/%s/price-history", id)
	code, rows := doArray(t, srv, req, tok)
	if code != 200 || len(rows) != 2 || rows[0]["new_paise"] != 5500.0 || rows[0]["old_paise"] != 4900.0 || rows[0]["changed_by_name"] != "Admin" ||
		rows[1]["old_paise"] != nil || rows[1]["bulk_id"] != nil || rows[1]["product_id"] != id {
		t.Fatalf("%d %v", code, rows)
	}
	if code, _ := do(t, srv, "GET", "/api/v1/products/"+id+"x/price-history", tok, ""); code != 404 {
		t.Fatalf("missing history: %d", code)
	}
}
