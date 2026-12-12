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
