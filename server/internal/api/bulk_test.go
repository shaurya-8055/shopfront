package api

import (
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

// bulkWorld makes a category with products A (12.00) and B (12.50) and a clock the test can move.
type bulkWorld struct {
	srv         *httptest.Server
	now         *time.Time
	admin, papa string
	cat, a, b   string
}

func newBulkWorld(t *testing.T) (w bulkWorld, call func(method, path, tok, body string) (int, map[string]any)) {
	now := time.Now()
	srv, st, fv := newTestServerAt(t, &now)
	w.srv, w.now, w.admin = srv, &now, asAdmin(t, srv, fv)
	w.papa, _ = asOwner(t, srv, st, fv)
	call = func(method, path, tok, body string) (int, map[string]any) { return do(t, srv, method, path, tok, body) }
	w.cat = newCat(t, srv, w.admin)
	w.a = newProd(t, srv, w.admin, w.cat, "")
	w.b = newProd(t, srv, w.admin, w.cat, "")
	call("PATCH", "/api/v1/products/"+w.a, w.admin, `{"name_en":"Aardvark pen"}`) // sorts before B's "Blue pen"
	call("PUT", "/api/v1/products/"+w.a+"/price", w.admin, `{"price_paise":1200,"base_price_paise":4900}`)
	call("PUT", "/api/v1/products/"+w.b+"/price", w.admin, `{"price_paise":1250,"base_price_paise":4900}`)
	return
}

func (w bulkWorld) body() string {
	return fmt.Sprintf(`{"category_id":%q,"mode":"ADD_RUPEES","amount":3,"round_to":100}`, w.cat)
}

func price(t *testing.T, call func(string, string, string, string) (int, map[string]any), tok, id string) float64 {
	_, b := call("GET", "/api/v1/products/"+id, tok, "")
	return b["price_paise"].(float64)
}

// preview POSTs a preview and returns the status and the decoded top-level array (nil for an error body).
func (w bulkWorld) preview(t *testing.T, tok, body string) (int, []map[string]any) {
	t.Helper()
	req, _ := http.NewRequest("POST", w.srv.URL+"/api/v1/bulk-price/preview", strings.NewReader(body))
	req.Header.Set("Authorization", "Bearer "+tok)
	req.Header.Set("Idempotency-Key", fmt.Sprintf("k_%d", time.Now().UnixNano()))
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	raw, _ := io.ReadAll(resp.Body)
	var rows []map[string]any
	json.Unmarshal(raw, &rows)
	return resp.StatusCode, rows
}

func TestBulk_ApplyThenUndo(t *testing.T) {
	w, call := newBulkWorld(t)
	code, b := call("POST", "/api/v1/bulk-price/apply", w.admin, w.body())
	id, _ := b["bulk_id"].(string)
	if code != 201 || id == "" || b["changed"] != 2.0 {
		t.Fatalf("%d %v", code, b)
	}
	if price(t, call, w.admin, w.a) != 1500 || price(t, call, w.admin, w.b) != 1600 {
		t.Fatal("prices not applied")
	}
	// undo-preview == undo, and writes nothing
	_, c1 := call("GET", "/api/v1/changes?since=0", w.admin, "")
	pcode, pv := call("GET", "/api/v1/bulk-price/"+id+"/undo-preview", w.admin, "")
	_, c2 := call("GET", "/api/v1/changes?since=0", w.admin, "")
	if pcode != 200 || pv["reverted"] != 2.0 || c1["next"] != c2["next"] || price(t, call, w.admin, w.a) != 1500 {
		t.Fatalf("%d %v", pcode, pv)
	}
	ucode, u := call("POST", "/api/v1/bulk-price/"+id+"/undo", w.admin, "")
	if ucode != 200 || fmt.Sprint(u) != fmt.Sprint(pv) || price(t, call, w.admin, w.a) != 1200 || price(t, call, w.admin, w.b) != 1250 {
		t.Fatalf("%d %v vs preview %v", ucode, u, pv)
	}
}

func TestBulkUndo_SkipsEditedSince(t *testing.T) {
	w, call := newBulkWorld(t)
	_, b := call("POST", "/api/v1/bulk-price/apply", w.admin, w.body())
	id := b["bulk_id"].(string)
	call("PUT", "/api/v1/products/"+w.b+"/price", w.papa, `{"price_paise":1700,"base_price_paise":1600}`)
	for _, req := range [][2]string{{"GET", "/undo-preview"}, {"POST", "/undo"}} {
		_, u := call(req[0], "/api/v1/bulk-price/"+id+req[1], w.admin, "")
		kept, _ := u["kept"].([]any)
		if u["reverted"] != 1.0 || len(kept) != 1 {
			t.Fatalf("%s: %v", req[1], u)
		}
		k := kept[0].(map[string]any)
		if k["product_id"] != w.b || k["name"] != "Blue pen" || k["changed_by"] != "Owner" {
			t.Fatalf("%v", k)
		}
	}
	if price(t, call, w.admin, w.a) != 1200 || price(t, call, w.admin, w.b) != 1700 {
		t.Fatal("wrong prices after undo")
	}
}

func TestBulkUndo_SkipsDeleted(t *testing.T) {
	w, call := newBulkWorld(t)
	_, b := call("POST", "/api/v1/bulk-price/apply", w.admin, w.body())
	id := b["bulk_id"].(string)
	call("DELETE", "/api/v1/products/"+w.b, w.admin, "")
	_, u := call("POST", "/api/v1/bulk-price/"+id+"/undo", w.admin, "")
	if kept, _ := u["kept"].([]any); u["reverted"] != 1.0 || len(kept) != 0 {
		t.Fatalf("%v", u)
	}
}

func TestBulkUndo_Twice(t *testing.T) {
	w, call := newBulkWorld(t)
	_, b := call("POST", "/api/v1/bulk-price/apply", w.admin, w.body())
	id := b["bulk_id"].(string)
	call("POST", "/api/v1/bulk-price/"+id+"/undo", w.admin, "")
	for _, req := range [][2]string{{"POST", "/undo"}, {"GET", "/undo-preview"}} {
		if code, e := call(req[0], "/api/v1/bulk-price/"+id+req[1], w.admin, ""); code != 409 || errCode(e) != "already_undone" {
			t.Fatalf("%d %v", code, e)
		}
	}
}

func TestBulkUndo_After24h(t *testing.T) {
	w, call := newBulkWorld(t)
	_, b := call("POST", "/api/v1/bulk-price/apply", w.admin, w.body())
	id := b["bulk_id"].(string)
	*w.now = w.now.Add(24*time.Hour + time.Minute)
	for _, req := range [][2]string{{"POST", "/undo"}, {"GET", "/undo-preview"}} {
		if code, e := call(req[0], "/api/v1/bulk-price/"+id+req[1], w.admin, ""); code != 409 || errCode(e) != "undo_expired" {
			t.Fatalf("%d %v", code, e)
		}
	}
	if price(t, call, w.admin, w.a) != 1500 {
		t.Fatal("expired undo changed a price")
	}
}

func TestBulkUndo_Missing(t *testing.T) {
	w, call := newBulkWorld(t)
	if code, e := call("POST", "/api/v1/bulk-price/nope/undo", w.admin, ""); code != 404 || errCode(e) != "not_found" {
		t.Fatalf("%d %v", code, e)
	}
}

func TestBulk_PreviewWritesNothing(t *testing.T) {
	w, call := newBulkWorld(t)
	_, c1 := call("GET", "/api/v1/changes?since=0", w.admin, "")
	code, rows := w.preview(t, w.admin, w.body())
	_, c2 := call("GET", "/api/v1/changes?since=0", w.admin, "")
	if code != 200 || len(rows) != 2 || rows[0]["old_paise"] != 1200.0 || rows[0]["new_paise"] != 1500.0 || rows[0]["name"] != "Aardvark pen" {
		t.Fatalf("preview rows: %d %v", code, rows)
	}
	if c1["next"] != c2["next"] || price(t, call, w.admin, w.a) != 1200 {
		t.Fatalf("preview wrote something")
	}
}

func TestBulk_NothingToChange422(t *testing.T) {
	w, call := newBulkWorld(t)
	body := fmt.Sprintf(`{"category_id":%q,"mode":"ADD_PERCENT","amount":0,"round_to":100}`, w.cat)
	if code, e := call("POST", "/api/v1/bulk-price/apply", w.admin, body); code != 422 || errCode(e) != "validation" {
		t.Fatalf("%d %v", code, e)
	}
}

func TestBulk_BadRequests(t *testing.T) {
	w, _ := newBulkWorld(t)
	for body, want := range map[string]int{
		`{"mode":"ADD_RUPEES","amount":1,"round_to":100}`:                                                      422,
		fmt.Sprintf(`{"category_id":%q,"mode":"ADD_RUPEES","amount":1}`, w.cat):                                422,
		fmt.Sprintf(`{"category_id":%q,"mode":"ADD_RUPEES","amount":1,"round_to":7}`, w.cat):                   422,
		fmt.Sprintf(`{"category_id":%q,"mode":"ADD_RUPEES","amount":1,"round_to":100,"x":1}`, w.cat):           422,
		`{"category_id":"0190a000-0000-7000-8000-000000000000","mode":"ADD_RUPEES","amount":1,"round_to":100}`: 404,
	} {
		if code, _ := w.preview(t, w.admin, body); code != want {
			t.Errorf("%s: %d", body, code)
		}
	}
}

func TestBulk_OwnerForbiddenAndNoToken(t *testing.T) {
	w, call := newBulkWorld(t)
	for _, r := range [][2]string{{"POST", "/preview"}, {"POST", "/apply"}, {"POST", "/x/undo"}, {"GET", "/x/undo-preview"}} {
		path := "/api/v1/bulk-price" + r[1]
		if code, e := call(r[0], path, w.papa, w.body()); code != http.StatusForbidden || errCode(e) != "forbidden" {
			t.Errorf("owner %s: %d %v", path, code, e)
		}
		if code, e := call(r[0], path, "", w.body()); code != 401 || errCode(e) != "unauthenticated" {
			t.Errorf("no token %s: %d %v", path, code, e)
		}
	}
	if price(t, call, w.admin, w.a) != 1200 {
		t.Fatal("price changed")
	}
}
