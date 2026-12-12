package api

import (
	"html"
	"io"
	"net/http"
	"net/url"
	"strings"
	"testing"

	"github.com/shaurya-8055/shopfront/server/internal/auth"
	"github.com/shaurya-8055/shopfront/server/internal/config"
	"github.com/shaurya-8055/shopfront/server/internal/store"
)

// pubActor returns a real staff user named Asha, so her name is stored as updated_by_name on what she writes.
func pubActor(t *testing.T, st *store.Store) store.Actor {
	t.Helper()
	u, err := st.UpsertGoogleUser(t.Context(), auth.Identity{Sub: "asha", Email: "asha@example.com", Name: "Asha", EmailVerified: true}, testAdminEmail, testNow)
	if err != nil {
		t.Fatal(err)
	}
	return store.Actor{ID: u.ID, Kind: "user", Role: "ADMIN", Name: "Asha"}
}

func pubGet(t *testing.T, srv, path string) (int, http.Header, string) {
	t.Helper()
	resp, err := http.Get(srv + path)
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	b, _ := io.ReadAll(resp.Body)
	return resp.StatusCode, resp.Header, string(b)
}

func pubCategory(t *testing.T, st *store.Store, name, style string, hidden bool) store.Category {
	t.Helper()
	c, err := st.CreateCategory(t.Context(), pubActor(t, st), store.Category{ID: store.NewTestID(), NameEN: name, DisplayStyle: style, IsHidden: hidden})
	if err != nil {
		t.Fatal(err)
	}
	return c
}

func pubProduct(t *testing.T, st *store.Store, cat, name string, mut func(*store.Product)) store.Product {
	t.Helper()
	p := store.Product{ID: store.NewTestID(), CategoryID: cat, NameEN: name, PricePaise: 7000, Unit: "PIECE"}
	if mut != nil {
		mut(&p)
	}
	out, err := st.CreateProduct(t.Context(), pubActor(t, st), p)
	if err != nil {
		t.Fatal(err)
	}
	return out
}

func newPublicServer(t *testing.T, mut func(*config.Config)) (string, *store.Store) {
	now := testNow
	srv, st, _, _ := newTestServerCfg(t, &now, mut)
	return srv.URL, st
}

func TestPublic_NoAuthAndHeaders(t *testing.T) {
	srv, _ := newPublicServer(t, nil)
	code, h, _ := pubGet(t, srv, "/")
	if code != 200 || !strings.HasPrefix(h.Get("Content-Type"), "text/html") || h.Get("Cache-Control") != "public, max-age=60" {
		t.Fatalf("%d %v", code, h)
	}
}

func TestPublic_HidesPrivate(t *testing.T) {
	srv, st := newPublicServer(t, nil)
	c := pubCategory(t, st, "Stationery", "TILES", false)
	hc := pubCategory(t, st, "Secret shelf", "TILES", true)
	vis := pubProduct(t, st, c.ID, "Visible pen", func(p *store.Product) {
		bc, n := "8901234567890", int64(98765432)
		p.Barcode, p.StockQty = &bc, &n
	})
	if vp, err := st.GetProduct(t.Context(), vis.ID); err != nil || vp.UpdatedByName == nil || *vp.UpdatedByName != "Asha" {
		t.Fatalf("private read must carry the staff name (else the Asha check proves nothing): %+v %v", vp, err)
	}
	pubProduct(t, st, c.ID, "Hidden pen", func(p *store.Product) { p.IsHidden = true })
	pubProduct(t, st, hc.ID, "Shelf item", nil)
	d := pubProduct(t, st, c.ID, "Deleted pen", nil)
	if err := st.DeleteProduct(t.Context(), pubActor(t, st), d.ID); err != nil {
		t.Fatal(err)
	}
	_, _, body := pubGet(t, srv, "/")
	if !strings.Contains(body, "Visible pen") {
		t.Fatal("visible product missing")
	}
	for _, bad := range []string{"Hidden pen", "Secret shelf", "Shelf item", "Deleted pen", "Asha", "8901234567890", "98765432"} {
		if strings.Contains(body, bad) {
			t.Errorf("body leaks %q", bad)
		}
	}
}

func TestPublic_EscapesNames(t *testing.T) {
	srv, st := newPublicServer(t, nil)
	c := pubCategory(t, st, "C", "PRICE_LIST", false)
	pubProduct(t, st, c.ID, "<script>alert(1)</script>", nil)
	_, _, body := pubGet(t, srv, "/")
	if !strings.Contains(body, "&lt;script&gt;") || strings.Contains(body, "<script>") {
		t.Fatal("name not escaped")
	}
}

func TestPublic_SearchAndCategory(t *testing.T) {
	srv, st := newPublicServer(t, func(c *config.Config) { c.ShopName = "Shop" })
	c1 := pubCategory(t, st, "Office", "PRICE_LIST", false)
	c2 := pubCategory(t, st, "Toys", "TILES", false)
	pubProduct(t, st, c1.ID, "Stapler", nil)
	pubProduct(t, st, c2.ID, "Teddy", nil)
	_, _, body := pubGet(t, srv, "/?q=stapler")
	if !strings.Contains(body, "Stapler") || strings.Contains(body, "Teddy") || !strings.Contains(body, `name="robots" content="noindex"`) {
		t.Fatal("search")
	}
	_, _, body = pubGet(t, srv, "/?c="+c2.ID)
	if !strings.Contains(body, "Teddy") || strings.Contains(body, "Stapler") {
		t.Fatal("category")
	}
	if strings.Contains(body, "noindex") {
		t.Fatal("category tab must be indexable")
	}
	if !strings.Contains(body, `<meta name="description" content="Shop – Toys">`) {
		t.Fatal("category description")
	}
	if !strings.Contains(body, `rel="canonical" href="https://shop.example.com/?c=`+c2.ID+`"`) {
		t.Fatal("category canonical")
	}
	_, _, body = pubGet(t, srv, "/")
	if !strings.Contains(body, `<meta name="description" content="Shop">`) {
		t.Fatal("root description")
	}
	if strings.Contains(body, "noindex") || !strings.Contains(body, `rel="canonical" href="https://shop.example.com/"`) {
		t.Fatal("root")
	}
}

func TestPublic_UnknownCategoryNoCanonical(t *testing.T) {
	srv, st := newPublicServer(t, nil)
	c := pubCategory(t, st, "C", "PRICE_LIST", false)
	pubProduct(t, st, c.ID, "Stapler", nil)
	_, _, body := pubGet(t, srv, "/?c=junk")
	if !strings.Contains(body, "noindex") || strings.Contains(body, `rel="canonical"`) {
		t.Fatal("unknown category must be noindex without canonical")
	}
}

func TestPublic_PageParam(t *testing.T) {
	srv, st := newPublicServer(t, nil)
	c := pubCategory(t, st, "C", "PRICE_LIST", false)
	pubProduct(t, st, c.ID, "Stapler", nil)
	_, _, base := pubGet(t, srv, "/")
	for _, q := range []string{"/?page=0", "/?page=-3", "/?page=abc"} {
		code, _, body := pubGet(t, srv, q)
		if code != 200 || !strings.Contains(body, "Stapler") || strings.Contains(body, "noindex") || body != base {
			t.Errorf("%s differs from /", q)
		}
	}
	code, _, body := pubGet(t, srv, "/?page=999")
	if code != 200 || strings.Contains(body, "Stapler") || strings.Contains(body, "page=1000") || !strings.Contains(body, "noindex") {
		t.Fatalf("page 999: %d", code)
	}
}

func TestPublic_WhatsApp(t *testing.T) {
	srv, st := newPublicServer(t, func(c *config.Config) { c.ShopWhatsApp = "918318992679" })
	c := pubCategory(t, st, "C", "PRICE_LIST", false)
	pubProduct(t, st, c.ID, "Pens & Pins #2?", nil)
	_, _, body := pubGet(t, srv, "/")
	want := "https://wa.me/918318992679?text=" + url.QueryEscape("Hi, do you have Pens & Pins #2? (₹70)?")
	if !strings.Contains(html.UnescapeString(body), want) { // html/template writes "+" as &#43;; a browser decodes it back
		t.Fatalf("missing %s", want)
	}
	srv2, st2 := newPublicServer(t, nil)
	c2 := pubCategory(t, st2, "C", "PRICE_LIST", false)
	pubProduct(t, st2, c2.ID, "Pen", nil)
	_, _, body = pubGet(t, srv2, "/")
	if strings.Contains(body, "wa.me") {
		t.Fatal("wa.me without a number")
	}
}

func TestPublic_Hindi(t *testing.T) {
	srv, st := newPublicServer(t, func(c *config.Config) { c.ShopWhatsApp = "918318992679" })
	c := pubCategory(t, st, "C", "PRICE_LIST", false)
	hi := "कलम"
	pubProduct(t, st, c.ID, "Pen", func(p *store.Product) { p.NameHI = &hi })
	pubProduct(t, st, c.ID, "Stapler", nil)
	_, _, body := pubGet(t, srv, "/?lang=hi")
	if !strings.Contains(body, "कलम") || !strings.Contains(body, "Stapler") || !strings.Contains(body, `<html lang="hi">`) {
		t.Fatal("names")
	}
	want := "https://wa.me/918318992679?text=" + url.QueryEscape("नमस्ते, क्या आपके पास Stapler (₹70) है?")
	if !strings.Contains(html.UnescapeString(body), want) { // html/template writes "+" as &#43;; a browser decodes it back
		t.Fatalf("missing %s", want)
	}
}

func TestPublic_PriceDisplay(t *testing.T) {
	srv, st := newPublicServer(t, nil)
	c := pubCategory(t, st, "C", "PRICE_LIST", false)
	mrp, low := int64(7500), int64(6000)
	pubProduct(t, st, c.ID, "WithMrp", func(p *store.Product) { p.MrpPaise = &mrp })
	pubProduct(t, st, c.ID, "LowMrp", func(p *store.Product) { p.MrpPaise = &low })
	pubProduct(t, st, c.ID, "Free", func(p *store.Product) { p.PricePaise = 0 })
	pubProduct(t, st, c.ID, "Chart", func(p *store.Product) { p.Unit = "SHEET" })
	_, _, body := pubGet(t, srv, "/")
	for _, w := range []string{"₹70", "<s>₹75</s>", "Ask for price", "/ sheet"} {
		if !strings.Contains(body, w) {
			t.Errorf("missing %q", w)
		}
	}
	if strings.Contains(body, "₹60") {
		t.Error("MRP below price shown")
	}
}

func TestPublic_RateLimitSeparate(t *testing.T) {
	srv, _ := newPublicServer(t, nil)
	var last int
	for i := 0; i < 31; i++ {
		last, _, _ = pubGet(t, srv, "/")
	}
	if last != 429 {
		t.Fatalf("31st = %d", last)
	}
	resp, err := http.Post(srv+"/api/v1/auth/google", "application/json", strings.NewReader(`{"id_token":"x"}`))
	if err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()
	if resp.StatusCode == 429 {
		t.Fatal("sign-in limiter was touched")
	}
}

func TestPublic_RobotsAndRoutes(t *testing.T) {
	srv, _ := newPublicServer(t, nil)
	code, h, body := pubGet(t, srv, "/robots.txt")
	if code != 200 || !strings.HasPrefix(h.Get("Content-Type"), "text/plain") || !strings.Contains(body, "Allow: /") {
		t.Fatalf("robots %d %q", code, body)
	}
	code, h, _ = pubGet(t, srv, "/nope")
	if code != 404 || !strings.HasPrefix(h.Get("Content-Type"), "application/json") {
		t.Fatalf("/nope = %d %v", code, h)
	}
	if code, _, _ = pubGet(t, srv, "/app"); code != 200 {
		t.Fatalf("/app = %d", code)
	}
}

func TestRupees(t *testing.T) {
	for in, want := range map[int64]string{7000: "₹70", 1250: "₹12.50", 5: "₹0.05"} {
		if got := rupees(in); got != want {
			t.Errorf("rupees(%d) = %q, want %q", in, got, want)
		}
	}
}

func TestUnitSuffix(t *testing.T) {
	en := map[string]string{"PIECE": "", "METRE": "/ metre", "SHEET": "/ sheet", "PACK": "/ pack", "DOZEN": "/ dozen", "KG": "/ kg"}
	hi := map[string]string{"PIECE": "", "METRE": "/ मीटर", "SHEET": "/ शीट", "PACK": "/ पैक", "DOZEN": "/ दर्जन", "KG": "/ किलो"}
	for u, w := range en {
		if got := unitSuffix(u, false); got != w {
			t.Errorf("%s en = %q", u, got)
		}
	}
	for u, w := range hi {
		if got := unitSuffix(u, true); got != w {
			t.Errorf("%s hi = %q", u, got)
		}
	}
}

func TestAskText(t *testing.T) {
	cases := []struct {
		price int64
		hi    bool
		want  string
	}{
		{7000, false, "Hi, do you have Pen (₹70)?"},
		{0, false, "Hi, do you have Pen?"},
		{7000, true, "नमस्ते, क्या आपके पास Pen (₹70) है?"},
		{0, true, "नमस्ते, क्या आपके पास Pen है?"},
	}
	for _, c := range cases {
		if got := askText("Pen", c.price, c.hi); got != c.want {
			t.Errorf("%v = %q", c, got)
		}
	}
}
