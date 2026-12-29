package store

import (
	"context"
	"fmt"
	"strings"
	"testing"
)

func pubCat(t *testing.T, s *Store, name string, sort int64, hidden bool) Category {
	t.Helper()
	c, err := s.CreateCategory(context.Background(), testActor, Category{ID: NewTestID(), NameEN: name, SortOrder: sort, DisplayStyle: "TILES", IsHidden: hidden})
	if err != nil {
		t.Fatal(err)
	}
	return c
}

func pubIDs(pg PublicPage) []string {
	var out []string
	for _, p := range pg.Products {
		out = append(out, p.ID)
	}
	return out
}

func eqIDs(got []string, want ...string) bool {
	return strings.Join(got, ",") == strings.Join(want, ",")
}

func TestPublicCatalog_OnlyVisible(t *testing.T) {
	s := OpenTest(t)
	ctx := context.Background()
	a, b := pubCat(t, s, "A", 0, false), pubCat(t, s, "B", 1, true)
	p1 := mustProd(t, s, a.ID, nil)
	mustProd(t, s, a.ID, func(p *Product) { p.IsHidden = true })
	p3 := mustProd(t, s, a.ID, nil)
	if err := s.DeleteProduct(ctx, testActor, p3.ID); err != nil {
		t.Fatal(err)
	}
	mustProd(t, s, b.ID, nil)
	pg, err := s.PublicCatalog(ctx, PublicQuery{})
	if err != nil {
		t.Fatal(err)
	}
	if len(pg.Categories) != 1 || pg.Categories[0].ID != a.ID || !eqIDs(pubIDs(pg), p1.ID) {
		t.Fatalf("%+v", pg)
	}
}

func TestPublicCatalog_HiddenCategoryByID(t *testing.T) {
	s := OpenTest(t)
	b := pubCat(t, s, "B", 0, false)
	mustProd(t, s, b.ID, nil)
	hide := true
	if _, err := s.PatchCategory(context.Background(), testActor, b.ID, CategoryPatch{IsHidden: &hide, Set: map[string]bool{"is_hidden": true}}); err != nil {
		t.Fatal(err)
	}
	pg, err := s.PublicCatalog(context.Background(), PublicQuery{CategoryID: b.ID})
	if err != nil || len(pg.Products) != 0 {
		t.Fatalf("%+v %v", pg, err)
	}
}

func TestPublicCatalog_Order(t *testing.T) {
	s := OpenTest(t)
	c2, c1 := pubCat(t, s, "Z", 2, false), pubCat(t, s, "Y", 1, false)
	a := mustProd(t, s, c2.ID, func(p *Product) { p.NameEN = "a" })
	b := mustProd(t, s, c1.ID, func(p *Product) { p.NameEN = "b" })
	c := mustProd(t, s, c1.ID, func(p *Product) { p.NameEN = "a" })
	f := mustProd(t, s, c2.ID, func(p *Product) { p.NameEN = "z"; p.IsFeatured = true })
	pg, err := s.PublicCatalog(context.Background(), PublicQuery{})
	if err != nil || !eqIDs(pubIDs(pg), f.ID, c.ID, b.ID, a.ID) {
		t.Fatalf("%v %v", pubIDs(pg), err)
	}
}

func TestPublicCatalog_FirstLivePhoto(t *testing.T) {
	s := OpenTest(t)
	ctx := context.Background()
	cat := pubCat(t, s, "A", 0, false)
	p := mustProd(t, s, cat.ID, func(p *Product) { p.NameEN = "a" })
	q := mustProd(t, s, cat.ID, func(p *Product) { p.NameEN = "b" })
	add := func(prod string, pos int, ch string) Photo {
		ph := testPhoto(prod)
		ph.Position = pos
		ph.ShaThumb, ph.ShaMedium = strings.Repeat(ch, 64), strings.Repeat(ch, 63)+"f"
		out, err := s.AddPhoto(ctx, testActor, ph)
		if err != nil {
			t.Fatal(err)
		}
		return out
	}
	dead := add(p.ID, 0, "1")
	add(p.ID, 2, "c")
	add(p.ID, 1, "b")
	only := add(q.ID, 0, "e")
	for _, id := range []string{dead.ID, only.ID} {
		if err := s.DeletePhoto(ctx, testActor, id); err != nil {
			t.Fatal(err)
		}
	}
	pg, err := s.PublicCatalog(ctx, PublicQuery{})
	if err != nil || len(pg.Products) != 2 {
		t.Fatalf("%+v %v", pg, err)
	}
	if g := pg.Products[0]; g.ShaThumb == nil || *g.ShaThumb != strings.Repeat("b", 64) || *g.ShaMedium != strings.Repeat("b", 63)+"f" {
		t.Fatalf("%+v", g)
	}
	if g := pg.Products[1]; g.ShaThumb != nil || g.ShaMedium != nil {
		t.Fatalf("%+v", g)
	}
}

func TestPublicCatalog_SearchAllWords(t *testing.T) {
	s := OpenTest(t)
	cat := pubCat(t, s, "A", 0, false)
	gel := mustProd(t, s, cat.ID, func(p *Product) { p.NameEN = "Blue gel pen" })
	mustProd(t, s, cat.ID, func(p *Product) { p.NameEN = "Blue pencil" })
	hi := mustProd(t, s, cat.ID, func(p *Product) { p.NameEN = "Zed"; p.NameHI = str("नीला कलम") })
	al := mustProd(t, s, cat.ID, func(p *Product) { p.NameEN = "Yak"; p.SearchAliases = str("Biro ballpoint") })
	for _, c := range []struct {
		q    string
		want []string
	}{{"blue gel", []string{gel.ID}}, {"BLUE GEL", []string{gel.ID}}, {"कलम", []string{hi.ID}}, {"ballpoint", []string{al.ID}}} {
		pg, err := s.PublicCatalog(context.Background(), PublicQuery{Search: c.q})
		if err != nil || !eqIDs(pubIDs(pg), c.want...) {
			t.Fatalf("%q: %v %v", c.q, pubIDs(pg), err)
		}
	}
}

func TestPublicCatalog_SearchWildcardsLiteral(t *testing.T) {
	s := OpenTest(t)
	cat := pubCat(t, s, "A", 0, false)
	cot := mustProd(t, s, cat.ID, func(p *Product) { p.NameEN = "100% cotton" })
	mustProd(t, s, cat.ID, func(p *Product) { p.NameEN = "1000 pins" })
	pg, err := s.PublicCatalog(context.Background(), PublicQuery{Search: "100%"})
	if err != nil || !eqIDs(pubIDs(pg), cot.ID) {
		t.Fatalf("%v %v", pubIDs(pg), err)
	}
	for _, q := range []string{"a_b", "'", `\`} {
		if _, err := s.PublicCatalog(context.Background(), PublicQuery{Search: q}); err != nil {
			t.Fatalf("%q: %v", q, err)
		}
	}
}

func TestPublicCatalog_Paging(t *testing.T) {
	s := OpenTest(t)
	ctx := context.Background()
	cat := pubCat(t, s, "A", 0, false)
	for i := 0; i < 61; i++ {
		mustProd(t, s, cat.ID, func(p *Product) { p.NameEN = fmt.Sprintf("p%02d", i) })
	}
	p1, _ := s.PublicCatalog(ctx, PublicQuery{Page: 1})
	p0, _ := s.PublicCatalog(ctx, PublicQuery{Page: 0})
	p2, _ := s.PublicCatalog(ctx, PublicQuery{Page: 2})
	p9, err := s.PublicCatalog(ctx, PublicQuery{Page: 9})
	if err != nil || len(p1.Products) != 60 || !p1.HasMore || len(p2.Products) != 1 || p2.HasMore || len(p9.Products) != 0 || p9.HasMore {
		t.Fatalf("%d %v %d %v %d %v %v", len(p1.Products), p1.HasMore, len(p2.Products), p2.HasMore, len(p9.Products), p9.HasMore, err)
	}
	if !eqIDs(pubIDs(p0), pubIDs(p1)...) {
		t.Fatal("page 0 != page 1")
	}
}

func TestPublicCatalog_TiedPositionSamePhoto(t *testing.T) {
	s := OpenTest(t)
	ctx := context.Background()
	cat := pubCat(t, s, "A", 0, false)
	p := mustProd(t, s, cat.ID, nil)
	for i, ch := range []string{"a", "b"} {
		ph := testPhoto(p.ID)
		ph.ShaThumb, ph.ShaMedium = strings.Repeat(ch, 64), strings.Repeat(ch, 63)+"f"
		out, err := s.AddPhoto(ctx, testActor, ph)
		if err != nil {
			t.Fatal(err)
		}
		// force distinct created_at: later insert gets the later time
		if _, err := s.db.ExecContext(ctx, `UPDATE photos SET created_at = ? WHERE id = ?`, "2026-01-0"+string(rune('1'+1-i))+"T00:00:00Z", out.ID); err != nil {
			t.Fatal(err)
		}
	}
	pg, err := s.PublicCatalog(ctx, PublicQuery{})
	if err != nil || len(pg.Products) != 1 {
		t.Fatalf("%+v %v", pg, err)
	}
	// photo "b" has the earlier created_at (day 01) and must win for both columns
	if g := pg.Products[0]; *g.ShaThumb != strings.Repeat("b", 64) || *g.ShaMedium != strings.Repeat("b", 63)+"f" {
		t.Fatalf("%+v", g)
	}
}

func TestPublicCatalog_ManyWordsSearch(t *testing.T) {
	s := OpenTest(t)
	pubCat(t, s, "A", 0, false)
	if _, err := s.PublicCatalog(context.Background(), PublicQuery{Search: strings.Repeat("w ", 5000)}); err != nil {
		t.Fatal(err)
	}
}

// pubPriced makes one product per rupee price, named "p<rupees>" so name order is not price order.
func pubPriced(t *testing.T, s *Store, cat string, rupees ...int64) map[int64]Product {
	t.Helper()
	out := map[int64]Product{}
	for _, r := range rupees {
		out[r] = mustProd(t, s, cat, func(p *Product) { p.NameEN = fmt.Sprintf("p%d", r); p.PricePaise = r * 100 })
	}
	return out
}

func pubQ(t *testing.T, s *Store, q PublicQuery) PublicPage {
	t.Helper()
	pg, err := s.PublicCatalog(context.Background(), q)
	if err != nil {
		t.Fatal(err)
	}
	return pg
}

func TestPublicCatalog_Filters(t *testing.T) {
	s := OpenTest(t)
	cat := pubCat(t, s, "A", 0, false)
	p := pubPriced(t, s, cat.ID, 5, 10, 50, 0)
	p[51] = mustProd(t, s, cat.ID, func(x *Product) { x.NameEN = "p51"; x.PricePaise = 5100; x.MrpPaise = i64(6000) })
	mustProd(t, s, cat.ID, func(x *Product) { x.NameEN = "ask"; x.PricePaise = 0; x.MrpPaise = i64(500) }) // ask-for-price: not an offer
	for _, c := range []struct {
		f    string
		want []string
	}{
		{"offer", []string{p[51].ID}},
		{"u10", []string{p[5].ID}},
		{"10to50", []string{p[10].ID, p[50].ID}},
		{"o50", []string{p[51].ID}},
		{"bogus", nil}, // set below
	} {
		got := pubIDs(pubQ(t, s, PublicQuery{Filter: c.f}))
		if c.f == "bogus" {
			if len(got) != 6 {
				t.Fatalf("bogus: %v", got)
			}
			continue
		}
		if len(got) != len(c.want) {
			t.Fatalf("%s: %v want %v", c.f, got, c.want)
		}
		seen := map[string]bool{}
		for _, id := range got {
			seen[id] = true
		}
		for _, id := range c.want {
			if !seen[id] {
				t.Fatalf("%s: %v want %v", c.f, got, c.want)
			}
		}
	}
}

func TestPublicCatalog_MatchingCount(t *testing.T) {
	s := OpenTest(t)
	cat := pubCat(t, s, "A", 0, false)
	pubPriced(t, s, cat.ID, 5, 10)
	mustProd(t, s, cat.ID, func(x *Product) { x.NameEN = "deal"; x.PricePaise = 5100; x.MrpPaise = i64(6000) })
	if pg := pubQ(t, s, PublicQuery{Filter: "offer"}); pg.Matching != 1 || pg.Total != 3 {
		t.Fatalf("matching %d total %d", pg.Matching, pg.Total)
	}
}

func TestPublicCatalog_PriceSort(t *testing.T) {
	s := OpenTest(t)
	cat := pubCat(t, s, "A", 0, false)
	p := pubPriced(t, s, cat.ID, 5, 10, 50, 51, 0)
	if got := pubIDs(pubQ(t, s, PublicQuery{Sort: "price_asc"})); !eqIDs(got, p[5].ID, p[10].ID, p[50].ID, p[51].ID, p[0].ID) {
		t.Fatalf("asc %v", got)
	}
	if got := pubIDs(pubQ(t, s, PublicQuery{Sort: "price_desc"})); !eqIDs(got, p[51].ID, p[50].ID, p[10].ID, p[5].ID, p[0].ID) {
		t.Fatalf("desc %v", got)
	}
	// equal prices: name_en, then id
	s2 := OpenTest(t)
	c2 := pubCat(t, s2, "A", 0, false)
	b := mustProd(t, s2, c2.ID, func(x *Product) { x.NameEN = "b" })
	a := mustProd(t, s2, c2.ID, func(x *Product) { x.NameEN = "a" })
	if got := pubIDs(pubQ(t, s2, PublicQuery{Sort: "price_asc"})); !eqIDs(got, a.ID, b.ID) {
		t.Fatalf("tie %v", got)
	}
}

func TestPublicCatalog_ZeroPriceFiltersAndSort(t *testing.T) {
	s := OpenTest(t)
	cat := pubCat(t, s, "A", 0, false)
	p := pubPriced(t, s, cat.ID, 0, 5, 20, 99)
	for _, f := range []string{"u10", "10to50", "o50"} {
		for _, id := range pubIDs(pubQ(t, s, PublicQuery{Filter: f})) {
			if id == p[0].ID {
				t.Fatalf("zero-price product in %s", f)
			}
		}
	}
	for _, so := range []string{"price_asc", "price_desc"} {
		got := pubIDs(pubQ(t, s, PublicQuery{Sort: so}))
		if len(got) != 4 || got[3] != p[0].ID {
			t.Fatalf("%s %v", so, got)
		}
	}
}

func TestPublicCatalog_FilterWithSearchAndPaging(t *testing.T) {
	s := OpenTest(t)
	cat := pubCat(t, s, "A", 0, false)
	for i := range PublicPageSize + 1 {
		mustProd(t, s, cat.ID, func(p *Product) { p.NameEN = fmt.Sprintf("Widget %03d", i); p.PricePaise = 500 })
	}
	mustProd(t, s, cat.ID, func(p *Product) { p.NameEN = "Widget big"; p.PricePaise = 9000 })
	mustProd(t, s, cat.ID, func(p *Product) { p.NameEN = "Other"; p.PricePaise = 500 })
	pg := pubQ(t, s, PublicQuery{Filter: "u10", Search: "widget"})
	if len(pg.Products) != PublicPageSize || !pg.HasMore {
		t.Fatalf("page1 %d %v", len(pg.Products), pg.HasMore)
	}
	pg = pubQ(t, s, PublicQuery{Filter: "u10", Search: "widget", Page: 2})
	if len(pg.Products) != 1 || pg.HasMore {
		t.Fatalf("page2 %d %v", len(pg.Products), pg.HasMore)
	}
}

func TestPublicCatalog_CountsAndTotal(t *testing.T) {
	s := OpenTest(t)
	ctx := context.Background()
	a, b, h := pubCat(t, s, "A", 0, false), pubCat(t, s, "B", 1, false), pubCat(t, s, "H", 2, true)
	mustProd(t, s, a.ID, func(p *Product) { p.NameEN = "x" })
	mustProd(t, s, a.ID, func(p *Product) { p.NameEN = "y" })
	mustProd(t, s, a.ID, func(p *Product) { p.IsHidden = true })
	d := mustProd(t, s, a.ID, nil)
	if err := s.DeleteProduct(ctx, testActor, d.ID); err != nil {
		t.Fatal(err)
	}
	mustProd(t, s, b.ID, nil)
	mustProd(t, s, h.ID, nil)
	pg := pubQ(t, s, PublicQuery{Search: "x", Filter: "o50"})
	if len(pg.Categories) != 2 || pg.Categories[0].Count != 2 || pg.Categories[1].Count != 1 {
		t.Fatalf("%+v", pg.Categories)
	}
	if pg.Total != 3 {
		t.Fatalf("total %d", pg.Total)
	}
	if pg = pubQ(t, s, PublicQuery{CategoryID: a.ID, Search: "x"}); pg.Total != 2 {
		t.Fatalf("total %d", pg.Total)
	}
}

func TestPublicFeatured(t *testing.T) {
	s := OpenTest(t)
	ctx := context.Background()
	a, hc := pubCat(t, s, "A", 0, false), pubCat(t, s, "H", 1, true)
	f1 := mustProd(t, s, a.ID, func(p *Product) { p.NameEN = "a"; p.IsFeatured = true })
	mustProd(t, s, a.ID, func(p *Product) { p.NameEN = "b"; p.IsFeatured = true })
	mustProd(t, s, a.ID, func(p *Product) { p.NameEN = "c" })
	mustProd(t, s, a.ID, func(p *Product) { p.IsFeatured = true; p.IsHidden = true })
	mustProd(t, s, hc.ID, func(p *Product) { p.IsFeatured = true })
	ph := testPhoto(f1.ID)
	ph.ShaThumb, ph.ShaMedium = strings.Repeat("b", 64), strings.Repeat("b", 63)+"f"
	if _, err := s.AddPhoto(ctx, testActor, ph); err != nil {
		t.Fatal(err)
	}
	all, err := s.PublicFeatured(ctx, 10)
	if err != nil || len(all) != 2 || all[0].ID != f1.ID {
		t.Fatalf("%+v %v", all, err)
	}
	if all[0].ShaThumb == nil || *all[0].ShaThumb != ph.ShaThumb || *all[0].ShaMedium != ph.ShaMedium || all[1].ShaThumb != nil {
		t.Fatalf("%+v", all)
	}
	if one, err := s.PublicFeatured(ctx, 1); err != nil || len(one) != 1 {
		t.Fatalf("%+v %v", one, err)
	}
}

func TestPublicShelves_PerCategoryLimit(t *testing.T) {
	s := OpenTest(t)
	ctx := context.Background()
	a, b, hc := pubCat(t, s, "A", 0, false), pubCat(t, s, "B", 1, false), pubCat(t, s, "H", 2, true)
	for i := range 10 {
		mustProd(t, s, a.ID, func(p *Product) { p.NameEN = fmt.Sprintf("a%02d", i) })
	}
	f := mustProd(t, s, a.ID, func(p *Product) { p.NameEN = "zz"; p.IsFeatured = true })
	mustProd(t, s, a.ID, func(p *Product) { p.NameEN = "a00 hidden"; p.IsHidden = true })
	gone := mustProd(t, s, a.ID, func(p *Product) { p.NameEN = "a00 gone" })
	if err := s.DeleteProduct(ctx, testActor, gone.ID); err != nil {
		t.Fatal(err)
	}
	bp := mustProd(t, s, b.ID, nil)
	mustProd(t, s, hc.ID, nil)
	got, err := s.PublicShelves(ctx, 8)
	if err != nil {
		t.Fatal(err)
	}
	if len(got) != 2 || len(got[a.ID]) != 8 || len(got[b.ID]) != 1 || got[b.ID][0].ID != bp.ID {
		t.Fatalf("%d shelves, a=%d b=%d", len(got), len(got[a.ID]), len(got[b.ID]))
	}
	if got[a.ID][0].ID != f.ID || got[a.ID][1].NameEN != "a00" || got[a.ID][7].NameEN != "a06" {
		t.Fatalf("order: %s %s %s", got[a.ID][0].NameEN, got[a.ID][1].NameEN, got[a.ID][7].NameEN)
	}
}

func TestPublicCatalog_ProductID(t *testing.T) {
	s := OpenTest(t)
	a := pubCat(t, s, "A", 0, false)
	p := mustProd(t, s, a.ID, nil)
	mustProd(t, s, a.ID, nil)
	h := mustProd(t, s, a.ID, func(p *Product) { p.IsHidden = true })
	if pg := pubQ(t, s, PublicQuery{ProductID: p.ID}); !eqIDs(pubIDs(pg), p.ID) {
		t.Fatalf("%v", pubIDs(pg))
	}
	if pg := pubQ(t, s, PublicQuery{ProductID: h.ID}); len(pg.Products) != 0 {
		t.Fatalf("hidden product listed: %v", pubIDs(pg))
	}
}

func TestPublicBrandCounts(t *testing.T) {
	s := OpenTest(t)
	a, hc := pubCat(t, s, "A", 0, false), pubCat(t, s, "H", 1, true)
	alias := "milton steel"
	mustProd(t, s, a.ID, func(p *Product) { p.NameEN = "Steel Bottle 1L"; p.SearchAliases = &alias })
	mustProd(t, s, a.ID, func(p *Product) { p.NameEN = "MILTON Flask" })
	mustProd(t, s, a.ID, func(p *Product) { p.NameEN = "Milton Hidden"; p.IsHidden = true })
	mustProd(t, s, hc.ID, func(p *Product) { p.NameEN = "Milton in hidden shelf" })
	mustProd(t, s, a.ID, func(p *Product) { p.NameEN = "Cello Pen" })
	got, err := s.PublicBrandCounts(context.Background(), []string{"Milton", "Pratap", "Cello"})
	if err != nil {
		t.Fatal(err)
	}
	if got["Milton"] != 2 || got["Pratap"] != 0 || got["Cello"] != 1 {
		t.Fatalf("%v", got)
	}
}
