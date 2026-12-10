package api

import (
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"

	"github.com/shaurya-8055/shopfront/server/internal/store"
)

// doRaw returns the body as a string for routes whose response is a JSON array.
func doRaw(t *testing.T, srv *httptest.Server, method, path, token string) (string, int) {
	t.Helper()
	req, _ := http.NewRequest(method, srv.URL+path, nil)
	req.Header.Set("Authorization", "Bearer "+token)
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	raw, _ := io.ReadAll(resp.Body)
	return string(raw), resp.StatusCode
}

func tapBody(pid, day string, n int) string {
	return fmt.Sprintf(`{"counts":[{"product_id":%q,"day":%q,"count":%d}]}`, pid, day, n)
}

func TestTaps_Accumulate(t *testing.T) {
	srv, st, _ := newTestServer(t)
	dev := asDevice(t, st)
	pid := store.NewTestID()
	for _, n := range []int{3, 4} {
		if code, m := do(t, srv, "POST", "/api/v1/taps", dev, tapBody(pid, "2026-12-10", n)); code != 200 || m["accepted"] != float64(1) {
			t.Fatalf("taps = %d %v", code, m)
		}
	}
	if got := st.TapCountForTest(t, pid, "2026-12-10"); got != 7 {
		t.Errorf("count = %d, want 7", got)
	}
}

func TestTaps_SameKeyOnce(t *testing.T) {
	srv, st, _ := newTestServer(t)
	dev := asDevice(t, st)
	pid := store.NewTestID()
	for i := 0; i < 2; i++ {
		if code, _ := doKey(t, srv, "POST", "/api/v1/taps", dev, tapBody(pid, "2026-12-10", 5), "same"); code != 200 {
			t.Fatal(code)
		}
	}
	if got := st.TapCountForTest(t, pid, "2026-12-10"); got != 5 {
		t.Errorf("count = %d, want 5", got)
	}
}

func TestTaps_OwnerForbidden(t *testing.T) {
	srv, st, fv := newTestServer(t)
	owner, _ := asOwner(t, srv, st, fv)
	if code, m := do(t, srv, "POST", "/api/v1/taps", owner, tapBody(store.NewTestID(), "2026-12-10", 1)); code != 403 || errCode(m) != "forbidden" {
		t.Errorf("owner taps = %d %v", code, m)
	}
}

func TestTaps_Validation(t *testing.T) {
	srv, st, _ := newTestServer(t)
	dev := asDevice(t, st)
	pid := store.NewTestID()
	for _, b := range []string{`{"counts":[]}`, tapBody("bad", "2026-12-10", 1), tapBody(pid, "2026-13-01", 1), tapBody(pid, "2026-12-10", 0), tapBody(pid, "2026-12-10", 100001)} {
		if code, m := do(t, srv, "POST", "/api/v1/taps", dev, b); code != 422 || errCode(m) != "validation" {
			t.Errorf("%s = %d %v", b, code, m)
		}
	}
}

func TestTopProducts_WindowIST(t *testing.T) {
	// 20:00 UTC on 10 Dec is 01:30 IST on 11 Dec: IST "today" is 2026-12-11.
	now := time.Date(2026, 12, 10, 20, 0, 0, 0, time.UTC)
	srv, st, fv := newTestServerAt(t, &now)
	admin := asAdmin(t, srv, fv)
	dev := asDevice(t, st)
	catID, a, b, gone := store.NewTestID(), store.NewTestID(), store.NewTestID(), store.NewTestID()
	do(t, srv, "POST", "/api/v1/categories", admin, fmt.Sprintf(`{"id":%q,"name_en":"C","sort_order":1,"display_style":"TILES","is_hidden":false}`, catID))
	for id, name := range map[string]string{a: "Alpha", b: "Beta", gone: "Gone"} {
		if code, m := do(t, srv, "POST", "/api/v1/products", admin, fmt.Sprintf(`{"id":%q,"category_id":%q,"name_en":%q,"price_paise":100,"unit":"PIECE"}`, id, catID, name)); code != 201 {
			t.Fatalf("product = %d %v", code, m)
		}
	}
	do(t, srv, "DELETE", "/api/v1/products/"+gone, admin, "")
	for _, c := range []struct {
		id, day string
		n       int
	}{{a, "2026-12-11", 2}, {a, "2026-12-05", 1}, {a, "2026-12-04", 100}, {b, "2026-12-11", 3}, {gone, "2026-12-11", 99}} {
		if code, m := do(t, srv, "POST", "/api/v1/taps", dev, tapBody(c.id, c.day, c.n)); code != 200 {
			t.Fatal(code, m)
		}
	}
	// days=7 from IST 12-11 is 12-05..12-11; 12-04 is out. A UTC window (12-04..12-10) would flip both.
	raw, _ := doRaw(t, srv, "GET", "/api/v1/stats/top-products?days=7", admin)
	want := fmt.Sprintf(`[{"product_id":%q,"name_en":"Alpha","count":3},{"product_id":%q,"name_en":"Beta","count":3}]`, a, b)
	if got := raw; got != want+"\n" {
		t.Errorf("got %s want %s", got, want)
	}
	for _, q := range []string{"0", "366", "x"} {
		if code, _ := do(t, srv, "GET", "/api/v1/stats/top-products?days="+q, admin, ""); code != 422 {
			t.Errorf("days=%s = %d", q, code)
		}
	}
}
