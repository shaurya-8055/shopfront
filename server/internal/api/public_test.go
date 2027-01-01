package api

import (
	"encoding/json"
	"fmt"
	"html"
	"io"
	"net/http"
	"net/url"
	"os"
	"regexp"
	"strings"
	"testing"
	"time"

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
	pubProduct(t, st, c.ID, "Hidden pen", func(p *store.Product) { p.IsHidden, p.IsFeatured = true, true })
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
	if !strings.Contains(body, "&lt;script&gt;alert(1)&lt;/script&gt;") || strings.Contains(body, "<script>alert(1)") {
		t.Fatal("name not escaped")
	}
}

func waCfg(c *config.Config) { c.ShopWhatsApp = "918318992679" }

func TestPublic_HomeSections(t *testing.T) {
	srv, st := newPublicServer(t, waCfg)
	c1 := pubCategory(t, st, "Pens and Pencils", "TILES", false)
	c2 := pubCategory(t, st, "Gifts", "TILES", false)
	pubCategory(t, st, "Secret", "TILES", true)
	pubProduct(t, st, c1.ID, "Pen", nil)
	pubProduct(t, st, c2.ID, "Mug", nil)
	_, _, body := pubGet(t, srv, "/")
	if !strings.Contains(body, `class="slides"`) || strings.Count(body, `class="slide s`) != 3 {
		t.Fatalf("slides: %d", strings.Count(body, `class="slide s`))
	}
	if n := strings.Count(body, `class="tile"`); n != 4 { // All + 2 visible + Offers
		t.Fatalf("tiles = %d", n)
	}
	if strings.Contains(body, "Trending this week") {
		t.Fatal("Trending without a featured product")
	}
	pubProduct(t, st, c1.ID, "Star pen", func(p *store.Product) { p.IsFeatured = true })
	_, _, body = pubGet(t, srv, "/")
	if !strings.Contains(body, "Trending this week") || strings.Contains(body, `class="strip"`) {
		t.Fatal("Home needs Trending and no school-list strip (the carousel has it)")
	}
	_, _, body = pubGet(t, srv, "/?c="+c1.ID)
	for _, bad := range []string{`class="slides"`, `class="strip"`, "Trending this week", `class="tile"`} {
		if strings.Contains(body, bad) {
			t.Errorf("category page has %s", bad)
		}
	}
	if !strings.Contains(body, `class="hero"`) || !strings.Contains(body, "2 items") {
		t.Error("category hero with count missing")
	}
	_, _, body = pubGet(t, srv, "/?c="+c2.ID)
	if !strings.Contains(body, "<p>1 item</p>") || strings.Contains(body, "1 items") {
		t.Error("one product must read \"1 item\"")
	}
}

func TestPublic_FilterAndSortParams(t *testing.T) {
	srv, st := newPublicServer(t, nil)
	c := pubCategory(t, st, "C", "TILES", false)
	for name, price := range map[string]int64{"Niner": 900, "Fiver": 500, "Eighter": 800, "Twenty": 2000, "Freebie": 0} {
		pubProduct(t, st, c.ID, name, func(p *store.Product) { p.PricePaise = price })
	}
	_, _, body := pubGet(t, srv, "/?f=u10&sort=price_asc")
	a, b, d := strings.Index(body, "Fiver"), strings.Index(body, "Eighter"), strings.Index(body, "Niner")
	if a < 0 || !(a < b && b < d) || strings.Contains(body, "Twenty") || strings.Contains(body, "Freebie") {
		t.Fatalf("order %d %d %d", a, b, d)
	}
	if !strings.Contains(body, `name="robots" content="noindex"`) || strings.Contains(body, `rel="canonical"`) {
		t.Fatal("filtered page must be noindex without canonical")
	}
	_, _, body = pubGet(t, srv, "/?c="+c.ID+"&q=er&lang=hi")
	if !strings.Contains(html.UnescapeString(body), `href="/?c=`+c.ID+`&f=offer&lang=hi&q=er"`) {
		t.Fatal("chip link loses c/q/lang")
	}
	for _, n := range []string{"Deal1", "Deal2"} {
		pubProduct(t, st, c.ID, n, func(p *store.Product) { m := int64(9900); p.PricePaise, p.MrpPaise = 5000, &m })
	}
	pubProduct(t, st, c.ID, "NoPriceMrp", func(p *store.Product) { m := int64(900); p.PricePaise, p.MrpPaise = 0, &m })
	for _, u := range []string{"/?f=offer", "/?c=" + c.ID + "&f=offer"} {
		_, _, body = pubGet(t, srv, u)
		if !strings.Contains(body, "<p>2 items</p>") || strings.Contains(body, "NoPriceMrp") {
			t.Fatalf("%s: hero count must match the 2 listed offers", u)
		}
	}
	_, _, body = pubGet(t, srv, "/?f=junk&sort=junk")
	if !strings.Contains(body, `class="slides"`) || strings.Contains(body, "noindex") {
		t.Fatal("junk f/sort must render as Home")
	}
}

func TestPublic_CardDataAttributes(t *testing.T) {
	srv, st := newPublicServer(t, waCfg)
	c := pubCategory(t, st, "C", "TILES", false)
	p := pubProduct(t, st, c.ID, "Chart", func(p *store.Product) { p.Unit = "SHEET" })
	_, _, body := pubGet(t, srv, "/")
	for _, w := range []string{`data-id="` + p.ID + `"`, `data-name="Chart"`, `data-price="7000"`, `data-unit="per sheet"`, `data-thumb=""`,
		`<span class="cartslot"></span>`, `class="ask"`} {
		if !strings.Contains(body, w) {
			t.Errorf("missing %s", w)
		}
	}
}

func TestPublic_ZeroPriceNoCart(t *testing.T) {
	srv, st := newPublicServer(t, waCfg)
	c := pubCategory(t, st, "C", "TILES", false)
	pubProduct(t, st, c.ID, "Free", func(p *store.Product) { p.PricePaise = 0 })
	_, _, body := pubGet(t, srv, "/")
	if !strings.Contains(body, "Ask for price") || !strings.Contains(body, `class="ask"`) {
		t.Fatal("ask fallback missing")
	}
	if strings.Contains(body, "data-price") || strings.Contains(body, "cartslot") {
		t.Fatal("price 0 must not be orderable")
	}
}

func TestPublic_NoWhatsAppHidesOrdering(t *testing.T) {
	srv, st := newPublicServer(t, nil)
	c := pubCategory(t, st, "C", "TILES", false)
	pubProduct(t, st, c.ID, "Pen", nil)
	_, _, body := pubGet(t, srv, "/")
	if !strings.Contains(body, `data-wa=""`) || strings.Count(body, `class="slide s`) != 1 {
		t.Fatal("data-wa or slides")
	}
	for _, bad := range []string{"cartslot", `class="ask"`, "wa.me", `class="strip"`, `href="#orders"`} {
		if strings.Contains(body, bad) {
			t.Errorf("has %s", bad)
		}
	}
	if strings.Count(body, `href="#profile"`) != 2 { // header icon and bottom nav: Profile (name, language, directions) stays without WhatsApp
		t.Error("profile links missing")
	}
}

func TestPublic_OffBadge(t *testing.T) {
	srv, st := newPublicServer(t, nil)
	c := pubCategory(t, st, "C", "TILES", false)
	mrp, same := int64(7500), int64(7000)
	pubProduct(t, st, c.ID, "Deal", func(p *store.Product) { p.MrpPaise = &mrp })
	pubProduct(t, st, c.ID, "Flat", func(p *store.Product) { p.MrpPaise = &same })
	_, _, body := pubGet(t, srv, "/")
	if strings.Count(body, "% OFF") != 1 || !strings.Contains(body, "6% OFF") {
		t.Fatal("en badge")
	}
	if _, _, body = pubGet(t, srv, "/?lang=hi"); !strings.Contains(body, "6% छूट") {
		t.Fatal("hi badge")
	}
}

func TestPublic_AssetsResolve(t *testing.T) {
	srv, st := newPublicServer(t, waCfg)
	for _, n := range []string{"Pens", "Notebooks", "Books", "Office", "Gifts", "Art", "Misc"} {
		c := pubCategory(t, st, n, "TILES", false)
		pubProduct(t, st, c.ID, n+" item", func(p *store.Product) { p.IsFeatured = true })
	}
	_, _, body := pubGet(t, srv, "/")
	urls := regexp.MustCompile(`/assets/[^"'()\s]+`).FindAllString(body, -1)
	if len(urls) < 10 {
		t.Fatalf("only %d asset URLs", len(urls))
	}
	for _, u := range urls {
		u = html.UnescapeString(u)
		if code, _, _ := pubGet(t, srv, u); code != 200 {
			t.Errorf("%s = %d", u, code)
		}
	}
	if !strings.Contains(body, `<script type="module" src="/assets/app.mjs`) {
		t.Error("module script tag missing")
	}
}

func i18nOf(t *testing.T, body string) map[string]string {
	t.Helper()
	const open = `<script type="application/json" id="i18n">`
	i := strings.Index(body, open)
	if i < 0 {
		t.Fatal("no #i18n")
	}
	rest := body[i+len(open):]
	var m map[string]string
	if err := json.Unmarshal([]byte(rest[:strings.Index(rest, "</script>")]), &m); err != nil {
		t.Fatal(err)
	}
	return m
}

func TestPublic_I18nJSON(t *testing.T) {
	srv, _ := newPublicServer(t, waCfg)
	_, _, body := pubGet(t, srv, "/")
	m := i18nOf(t, body)
	for _, k := range []string{"cart", "send", "pickup", "delivery", "wa", "maps", "switchHref"} {
		if _, ok := m[k]; !ok {
			t.Errorf("missing key %s", k)
		}
	}
	if m["wa"] != "918318992679" || m["switchHref"] != "/?lang=hi" {
		t.Errorf("wa %q switchHref %q", m["wa"], m["switchHref"])
	}
	if _, _, body = pubGet(t, srv, "/?lang=hi"); i18nOf(t, body)["cart"] != "आपका कार्ट" {
		t.Error("hindi cart label")
	}
}

func TestCategoryIcon(t *testing.T) {
	for in, want := range map[string]string{
		"Pens and Pencils": "pencil", "Notebooks and Registers": "notebook", "Books": "books",
		"Office and School Supplies": "paperclip", "Gifts": "gift", "Art & Craft": "palette",
		"Chart Paper": "memo", "Open shelf": "memo",
		"Bottles & Flasks": "cup-straw", "Lunch Boxes": "bento", "Sippers": "cup-straw", "Tiffin": "bento",
	} {
		if got := categoryIcon(in); got != want {
			t.Errorf("categoryIcon(%q) = %q, want %q", in, got, want)
		}
	}
}

func TestProductIcon(t *testing.T) {
	for in, want := range map[string]string{
		"Apsara Platinum Pencil": "pencil", "Linc Pentonic Ball Pen": "pen", "Camlin Geometry Box": "set-square",
		"Scale 30 cm": "ruler", "Luxor Highlighter": "crayon", "Camlin Permanent Marker": "crayon",
		"Spiral Notebook A5": "notepad", "Long Register 200 Pages": "notebook", "Drawing Book A4": "books",
		"A4 Paper Sheet": "page", "Chart Paper": "page", "Stapler Pins No 10": "paperclip",
		"Faber-Castell Eraser": "cat", "Cello Tape 1 inch": "cat",
		"Milton Steel Lunch Box": "bento", "Milton Thermosteel Flask": "cup-straw", "Pratap Water Bottle": "cup-straw",
		"Gift Box Set": "gift", "Kids Sipper": "cup-straw",
	} {
		if got := productIcon(in, "cat"); got != want {
			t.Errorf("productIcon(%q) = %q, want %q", in, got, want)
		}
	}
	for _, ic := range productIconRules { // every icon a rule names must be a shipped asset
		if _, ok := assets[ic.icon+".webp"]; !ok {
			t.Errorf("no asset %s.webp", ic.icon)
		}
	}
}

func TestCategoryIconAssets(t *testing.T) {
	for _, ic := range iconRules {
		if _, ok := assets[ic.icon+".webp"]; !ok {
			t.Errorf("no asset %s.webp", ic.icon)
		}
	}
}

func TestUnitPerAndOffPercent(t *testing.T) {
	for _, c := range []struct {
		unit string
		hi   bool
		want string
	}{{"SHEET", false, "per sheet"}, {"SHEET", true, "प्रति शीट"}, {"METRE", false, "per metre"}, {"PACK", true, "प्रति पैक"},
		{"DOZEN", false, "per dozen"}, {"KG", true, "प्रति किलो"}, {"PIECE", false, ""}, {"", true, ""}} {
		if got := unitPer(c.unit, c.hi); got != c.want {
			t.Errorf("unitPer(%s,%v) = %q", c.unit, c.hi, got)
		}
	}
	m := func(v int64) *int64 { return &v }
	for _, c := range []struct {
		price int64
		mrp   *int64
		want  int
	}{{7000, m(7500), 6}, {7000, nil, 0}, {7000, m(7000), 0}, {7000, m(6000), 0}, {0, m(7500), 0}, {5000, m(10000), 50}} {
		if got := offPercent(c.price, c.mrp); got != c.want {
			t.Errorf("offPercent(%d,%v) = %d, want %d", c.price, c.mrp, got, c.want)
		}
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
	// The bucket refills 2 a second while pages render, so which request first gets 429 depends on speed.
	ok, code := 0, 0
	for i := 0; i < 60 && code != 429; i++ {
		if code, _, _ = pubGet(t, srv, "/"); code == 200 {
			ok++
		}
	}
	if code != 429 || ok < 30 {
		t.Fatalf("last = %d after %d successes, want 429 after at least 30", code, ok)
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

// TestPublic_Preview serves a seeded shop on PREVIEW_ADDR until killed, for screenshots and browser
// checks. Not a CI test: skipped unless PREVIEW_ADDR is set. PREVIEW_NO_WA=1 serves it without WhatsApp.
func TestPublic_Preview(t *testing.T) {
	addr := os.Getenv("PREVIEW_ADDR")
	if addr == "" {
		t.Skip("set PREVIEW_ADDR=127.0.0.1:8099 to serve a seeded page")
	}
	st := store.OpenTest(t)
	cfg := config.Config{AdminEmail: testAdminEmail, MediaDir: t.TempDir(), PublicBaseURL: "http://" + addr, ShopTZ: istZone(t),
		ShopName: "Pooja Book Dipo", ShopWhatsApp: "918318992679", ShopMapsURL: "https://maps.google.com/?q=Pooja+Book+Dipo"}
	if os.Getenv("PREVIEW_NO_WA") != "" {
		cfg.ShopWhatsApp = ""
	}
	pens := pubCategory(t, st, "Pens and Pencils", "TILES", false)
	books := pubCategory(t, st, "Notebooks and Registers", "TILES", false)
	office := pubCategory(t, st, "Office and School Supplies", "PRICE_LIST", false)
	add := func(cat, name string, paise, mrp int64, unit, pack string, featured bool) {
		pubProduct(t, st, cat, name, func(p *store.Product) {
			p.PricePaise, p.Unit, p.IsFeatured = paise, unit, featured
			if mrp > 0 {
				p.MrpPaise = &mrp
			}
			if pack != "" {
				p.PackSize = &pack
			}
		})
	}
	add(pens.ID, "Cello Gripper Pen", 1000, 0, "PIECE", "", false)
	add(pens.ID, "Reynolds Trimax Pen", 5000, 6000, "PIECE", "", false)
	add(pens.ID, "Apsara Platinum Pencils", 5000, 0, "PACK", "Pack of 10", true)
	add(pens.ID, "Natraj Eraser", 500, 0, "PIECE", "", false)
	add(pens.ID, "Camlin Geometry Box", 12000, 12500, "PIECE", "", true)
	add(books.ID, "Classmate Notebook 172 Pages", 6000, 0, "PIECE", "", false)
	add(books.ID, "Long Register 200 Pages", 9000, 0, "PIECE", "", false)
	add(books.ID, "Drawing Copy", 0, 0, "PIECE", "", false)
	add(office.ID, "Chart Paper", 1000, 0, "SHEET", "", false)
	add(office.ID, "A4 Paper Sheet", 100, 0, "SHEET", "", false)
	add(office.ID, "Brown Cover Roll", 1500, 0, "METRE", "", false)
	add(office.ID, "Fevistik Glue Stick", 1500, 0, "PIECE", "", false)
	h := New(Deps{Store: st, Verifier: &fakeVerifier{}, Now: time.Now, Config: cfg})
	t.Logf("serving http://%s", addr)
	t.Fatal(http.ListenAndServe(addr, h))
}

func TestPublic_HomeShelves(t *testing.T) {
	srv, st := newPublicServer(t, nil)
	c1 := pubCategory(t, st, "Pens", "TILES", false)
	c2 := pubCategory(t, st, "Office", "PRICE_LIST", false)
	pubCategory(t, st, "Empty", "TILES", false)
	for i := range 10 {
		pubProduct(t, st, c1.ID, fmt.Sprintf("Pen %02d", i), nil)
	}
	pubProduct(t, st, c2.ID, "Stapler", func(p *store.Product) { p.IsFeatured = true })
	_, _, body := pubGet(t, srv, "/")
	for _, c := range []store.Category{c1, c2} {
		if !strings.Contains(body, `<a href="/?c=`+c.ID+`">See all →</a>`) {
			t.Errorf("no See all for %s", c.NameEN)
		}
	}
	if strings.Contains(body, "<h2>Empty") || strings.Contains(body, `id="all"`) || strings.Contains(body, "All products") {
		t.Error("home must have shelves only: no empty shelf, no all-products grid")
	}
	if !strings.Contains(body, "Pen 07") || strings.Contains(body, "Pen 08") {
		t.Error("a shelf shows the first 8 products")
	}
	if !strings.Contains(body, "Trending this week") || !strings.Contains(body, "<small>10 items</small>") {
		t.Error("Trending or shelf count missing")
	}
	if strings.Contains(body, `class="row"`) {
		t.Error("shelves are always cards")
	}
}

func TestPublic_BrandChips(t *testing.T) {
	srv, st := newPublicServer(t, nil)
	c := pubCategory(t, st, "Bottles", "TILES", false)
	pubProduct(t, st, c.ID, "Milton Thermosteel Flask", nil)
	_, _, body := pubGet(t, srv, "/")
	if !strings.Contains(body, "Shop by brand") || !strings.Contains(body, `href="/?q=Milton"`) || strings.Contains(body, `href="/?q=Pratap"`) {
		t.Fatal("brand chips: Milton only")
	}
	if _, _, body = pubGet(t, srv, "/?c="+c.ID); strings.Contains(body, "Shop by brand") {
		t.Fatal("brands are on home only")
	}
}

func TestPublic_GiftsLead(t *testing.T) {
	srv, st := newPublicServer(t, waCfg)
	pens := pubCategory(t, st, "Pens", "TILES", false)
	lunch := pubCategory(t, st, "Lunch Boxes", "TILES", false)
	bottles := pubCategory(t, st, "Bottles", "TILES", false)
	gifts := pubCategory(t, st, "Gift Boxes", "TILES", false)
	for _, c := range []store.Category{pens, lunch, bottles, gifts} {
		pubProduct(t, st, c.ID, c.NameEN+" item", nil)
	}
	_, _, body := pubGet(t, srv, "/")
	order := []string{"Gift Boxes item", "Bottles item", "Lunch Boxes item", "Pens item"} // shelves: gifts, bottles, lunch, then the rest
	for i := 1; i < len(order); i++ {
		if strings.Index(body, order[i-1]) > strings.Index(body, order[i]) {
			t.Fatalf("%q should come before %q", order[i-1], order[i])
		}
	}
	if !strings.Contains(body, `class="bbtn" href="/?c=`+gifts.ID+`"`) {
		t.Fatal("the gift banner's button opens the gift category")
	}
}

func TestPublic_AllView(t *testing.T) {
	srv, st := newPublicServer(t, waCfg)
	c := pubCategory(t, st, "C", "TILES", false)
	for i := range store.PublicPageSize + 1 {
		pubProduct(t, st, c.ID, fmt.Sprintf("Item %03d", i), func(p *store.Product) { p.IsFeatured = i == 0 })
	}
	_, _, home := pubGet(t, srv, "/")
	_, _, body := pubGet(t, srv, "/?all=1")
	for _, page := range []string{home, body} {
		if strings.Contains(page, "#all") {
			t.Error("a #all link is left")
		}
	}
	if !strings.Contains(home, `href="/?all=1"`) {
		t.Error("home has no link to the All view")
	}
	if !strings.Contains(body, "<h1>All products</h1>") || !strings.Contains(body, "Item 059") || strings.Contains(body, `class="slides"`) {
		t.Fatal("all view must be the full grid")
	}
	if !strings.Contains(body, `rel="canonical" href="https://shop.example.com/?all=1"`) || strings.Contains(body, "noindex") {
		t.Fatal("clean all view: canonical /?all=1")
	}
	if !strings.Contains(body, `<a class="more" href="/?all=1&amp;page=2">`) || !strings.Contains(body, `href="/?all=1&amp;f=offer"`) ||
		!strings.Contains(body, `<input type="hidden" name="all" value="1">`) {
		t.Fatal("more link, chips and sort must keep all=1")
	}
	_, _, body = pubGet(t, srv, "/?all=1&page=2")
	if !strings.Contains(body, "Item 060") || !strings.Contains(body, "noindex") || strings.Contains(body, `rel="canonical"`) {
		t.Fatal("page 2")
	}
	if !strings.Contains(body, `href="/?all=1&amp;f=offer"`) || !strings.Contains(body, `href="/?all=1"`) {
		t.Fatal("page 2 chips must keep all=1")
	}
	_, _, body = pubGet(t, srv, "/?f=offer")
	if !strings.Contains(body, `href="/?all=1"`) || strings.Contains(body, `class="slides"`) {
		t.Fatal("the All chip of a filtered view goes to the All view, not home")
	}
}

func TestPublic_ProductView(t *testing.T) {
	srv, st := newPublicServer(t, nil)
	c := pubCategory(t, st, "Bottles", "PRICE_LIST", false)
	other := pubCategory(t, st, "Pens", "TILES", false)
	p := pubProduct(t, st, c.ID, "Milton Flask", nil)
	pubProduct(t, st, c.ID, "Pratap Bottle", nil)
	pubProduct(t, st, other.ID, "Gel Pen", nil)
	h := pubProduct(t, st, c.ID, "Hidden Jar", func(p *store.Product) { p.IsHidden = true })
	code, _, body := pubGet(t, srv, "/?p="+p.ID)
	if code != 200 || !strings.Contains(body, "<h1>Milton Flask</h1>") || !strings.Contains(body, `rel="canonical" href="https://shop.example.com/?p=`+p.ID+`"`) {
		t.Fatalf("product view %d", code)
	}
	if strings.Count(body, `data-id="`+p.ID+`"`) != 1 || strings.Contains(body, `class="row"`) || !strings.Contains(body, `class="card"`) {
		t.Fatal("the product shows once, as a card")
	}
	if !strings.Contains(body, "More in Bottles") || !strings.Contains(body, "Pratap Bottle") || strings.Contains(body, "Gel Pen") {
		t.Fatal("More in shelf")
	}
	if strings.Contains(body, "noindex") || strings.Contains(body, `class="chips"`) {
		t.Fatal("product view: indexable, no filter chips")
	}
	for _, id := range []string{h.ID, "junk"} {
		code, _, body = pubGet(t, srv, "/?p="+id)
		if code != 200 || !strings.Contains(body, "noindex") || strings.Contains(body, "Hidden Jar") || !strings.Contains(body, ">See all<") ||
			strings.Contains(body, `rel="canonical"`) {
			t.Errorf("%s: want 200 empty state, noindex, See all", id)
		}
	}
}

func pubBanner(t *testing.T, st *store.Store, sha, title, kind string, id *string) {
	t.Helper()
	if _, err := st.CreateBanner(t.Context(), pubActor(t, st), sha, title, kind, id); err != nil {
		t.Fatal(err)
	}
}

func TestPublic_Posters(t *testing.T) {
	srv, st := newPublicServer(t, waCfg)
	c := pubCategory(t, st, "Bottles", "TILES", false)
	p := pubProduct(t, st, c.ID, "Flask", nil)
	_, _, body := pubGet(t, srv, "/")
	if strings.Count(body, `class="slide s`) != 3 || strings.Contains(body, `class="slide poster"`) {
		t.Fatal("no posters: the three built-in slides")
	}
	h := pubProduct(t, st, c.ID, "Jar", nil)
	pubBanner(t, st, "s1", "Diwali offer", "CATEGORY", &c.ID)
	pubBanner(t, st, "s2", "", "PRODUCT", &p.ID)
	pubBanner(t, st, "s3", "Gone", "PRODUCT", &h.ID)
	pubBanner(t, st, "s4", "", "NONE", nil)
	if err := st.DeleteProduct(t.Context(), pubActor(t, st), h.ID); err != nil {
		t.Fatal(err)
	}
	_, _, body = pubGet(t, srv, "/")
	for _, w := range []string{
		`<section class="slide poster"><a href="/?c=` + c.ID + `"><img src="/media/s1.webp" width="1200" height="600" alt="Diwali offer"></a></section>`,
		`<section class="slide poster"><a href="/?p=` + p.ID + `"><img src="/media/s2.webp" width="1200" height="600" loading="lazy" alt="Flask"></a></section>`,
		`<section class="slide poster"><img src="/media/s3.webp" width="1200" height="600" loading="lazy" alt="Gone"></section>`,
		`<section class="slide poster"><img src="/media/s4.webp" width="1200" height="600" loading="lazy" alt=""></section>`,
	} {
		if !strings.Contains(body, w) {
			t.Errorf("missing %s", w)
		}
	}
	if a, b := strings.Index(body, "s1.webp"), strings.Index(body, "s4.webp"); a < 0 || a > b {
		t.Error("posters out of order")
	}
	if strings.Count(body, `class="slide s`) != 1 || strings.Contains(body, "Stationery, Books &amp; Gifts") || !strings.Contains(body, "Got a school book list?") {
		t.Fatal("with posters only the school-list slide stays")
	}
	if i, j := strings.Index(body, "s4.webp"), strings.Index(body, "Got a school book list?"); i > j {
		t.Error("school-list slide comes after the posters")
	}
}

func TestPublic_HindiLinks(t *testing.T) {
	srv, st := newPublicServer(t, nil)
	c := pubCategory(t, st, "Bottles", "TILES", false)
	pubProduct(t, st, c.ID, "Milton Flask", nil)
	pubBanner(t, st, "s1", "", "CATEGORY", &c.ID)
	_, _, body := pubGet(t, srv, "/?lang=hi")
	for _, w := range []string{
		`<a href="/?c=` + c.ID + `&amp;lang=hi">सभी देखें →</a>`, `href="/?lang=hi&amp;q=Milton"`,
		`<a href="/?c=` + c.ID + `&amp;lang=hi"><img src="/media/s1.webp"`, `href="/?all=1&amp;lang=hi"`,
		"ब्रांड से खरीदें", "पेन, बोतल, गिफ्ट खोजें…",
	} {
		if !strings.Contains(body, w) {
			t.Errorf("missing %s", w)
		}
	}
	m := i18nOf(t, body)
	if m["pause"] != "बैनर रोकें" {
		t.Error("pause label")
	}
	_, _, body = pubGet(t, srv, "/?all=1&lang=hi&page=1")
	if !strings.Contains(body, `href="/?all=1&amp;f=offer&amp;lang=hi"`) {
		t.Error("all view chips keep lang=hi")
	}
}

func TestPublic_PauseButtonMarkup(t *testing.T) {
	srv, _ := newPublicServer(t, waCfg)
	pause := regexp.MustCompile(`<button class="pause" type="button" aria-pressed="false" aria-label="([^"]+)" hidden>`)
	_, _, body := pubGet(t, srv, "/")
	if m := pause.FindStringSubmatch(body); m == nil || m[1] != "Pause banners" {
		t.Fatal("three slides: a hidden pause button labelled Pause banners")
	}
	if _, _, body = pubGet(t, srv, "/?lang=hi"); pause.FindStringSubmatch(body) == nil || pause.FindStringSubmatch(body)[1] != "बैनर रोकें" {
		t.Fatal("hindi pause label")
	}
	if _, _, body = pubGet(t, srv, "/?all=1"); strings.Contains(body, `class="pause"`) {
		t.Fatal("no carousel, no pause button")
	}
	// one poster and no WhatsApp number: a single slide, so no button
	one, st1 := newPublicServer(t, nil)
	pubBanner(t, st1, "s1", "", "NONE", nil)
	if _, _, body = pubGet(t, one, "/"); strings.Count(body, `<section class="slide`) != 1 || strings.Contains(body, `class="pause"`) {
		t.Fatal("single slide must have no pause button")
	}
}

// A linked poster without a title is named after its target, so the link is not unnamed.
func TestPublic_UntitledPosterAlt(t *testing.T) {
	srv, st := newPublicServer(t, nil)
	c := pubCategory(t, st, "Bottles", "TILES", false)
	hi := "बोतलें"
	if _, err := st.PatchCategory(t.Context(), pubActor(t, st), c.ID, store.CategoryPatch{NameHI: &hi, Set: map[string]bool{"name_hi": true}}); err != nil {
		t.Fatal(err)
	}
	p := pubProduct(t, st, c.ID, "Flask", nil)
	pubBanner(t, st, "s1", "", "CATEGORY", &c.ID)
	pubBanner(t, st, "s2", "", "PRODUCT", &p.ID)
	pubBanner(t, st, "s3", "", "NONE", nil)
	for url, alts := range map[string][]string{"/": {"Bottles", "Flask", ""}, "/?lang=hi": {"बोतलें", "Flask", ""}} {
		_, _, body := pubGet(t, srv, url)
		for i, alt := range alts {
			m := regexp.MustCompile(fmt.Sprintf(`src="/media/s%d\.webp"[^>]* alt="([^"]*)"`, i+1)).FindStringSubmatch(body)
			if m == nil || m[1] != alt {
				t.Errorf("%s s%d: alt = %v, want %q", url, i+1, m, alt)
			}
		}
	}
}

func TestPublic_MissingProductHeading(t *testing.T) {
	srv, _ := newPublicServer(t, nil)
	for url, want := range map[string]string{"/?p=junk": "<h1>Not found</h1>", "/?p=junk&lang=hi": "<h1>नहीं मिला</h1>"} {
		if _, _, body := pubGet(t, srv, url); !strings.Contains(body, want) || strings.Contains(body, "<h1>All products") {
			t.Errorf("%s: want %s", url, want)
		}
	}
}
