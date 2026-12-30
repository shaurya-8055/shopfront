package store

import (
	"context"
	"errors"
	"strings"
	"testing"
)

func mustBanner(t *testing.T, s *Store, kind string, linkID *string) Banner {
	t.Helper()
	b, err := s.CreateBanner(context.Background(), testActor, "sha", "", kind, linkID)
	if err != nil {
		t.Fatal(err)
	}
	return b
}

// wantOrder checks ListBanners returns exactly ids, numbered 0..n-1.
func wantOrder(t *testing.T, s *Store, ids ...string) []Banner {
	t.Helper()
	list, err := s.ListBanners(context.Background())
	if err != nil {
		t.Fatal(err)
	}
	if len(list) != len(ids) {
		t.Fatalf("%d banners, want %d", len(list), len(ids))
	}
	for i, b := range list {
		if b.ID != ids[i] || b.Position != i {
			t.Fatalf("list[%d] = %s at %d, want %s", i, b.ID, b.Position, ids[i])
		}
	}
	return list
}

func TestBanners_CreateListOrder(t *testing.T) {
	s := OpenTest(t)
	cat := mustCat(t, s)
	p := mustProd(t, s, cat.ID, nil)
	a := mustBanner(t, s, "NONE", nil)
	b := mustBanner(t, s, "CATEGORY", &cat.ID)
	c := mustBanner(t, s, "PRODUCT", &p.ID)
	list := wantOrder(t, s, a.ID, b.ID, c.ID)
	if list[0].LinkLabel != nil || list[0].LinkID != nil || !list[0].Active || list[0].Sha != "sha" || list[0].CreatedAt == "" {
		t.Fatalf("none = %+v", list[0])
	}
	if list[1].LinkLabel == nil || *list[1].LinkLabel != cat.NameEN || *list[1].LinkID != cat.ID {
		t.Fatalf("category = %+v", list[1])
	}
	if list[2].LinkLabel == nil || *list[2].LinkLabel != p.NameEN || c.LinkLabel == nil {
		t.Fatalf("product = %+v", list[2])
	}
}

func TestBanners_BadLink(t *testing.T) {
	s := OpenTest(t)
	ctx := context.Background()
	cat := mustCat(t, s)
	p := mustProd(t, s, cat.ID, nil)
	if err := s.DeleteProduct(ctx, testActor, p.ID); err != nil {
		t.Fatal(err)
	}
	unknown := NewTestID()
	if _, err := s.CreateBanner(ctx, testActor, "sha", "", "CATEGORY", &unknown); !errors.Is(err, ErrBadLink) {
		t.Fatalf("unknown category: %v", err)
	}
	if _, err := s.CreateBanner(ctx, testActor, "sha", "", "PRODUCT", &p.ID); !errors.Is(err, ErrBadLink) {
		t.Fatalf("deleted product: %v", err)
	}
	var v ErrValidation
	for name, c := range map[string]struct {
		title, kind string
		id          *string
	}{
		"NONE with id":  {"", "NONE", &cat.ID},
		"missing id":    {"", "CATEGORY", nil},
		"unknown kind":  {"", "PAGE", &cat.ID},
		"title over 80": {strings.Repeat("a", 81), "NONE", nil},
	} {
		if _, err := s.CreateBanner(ctx, testActor, "sha", c.title, c.kind, c.id); !errors.As(err, &v) {
			t.Fatalf("%s: %v", name, err)
		}
	}
	wantOrder(t, s)
}

func TestBanners_MaxActive(t *testing.T) {
	s := OpenTest(t)
	ctx := context.Background()
	var ids []string
	for range 10 {
		ids = append(ids, mustBanner(t, s, "NONE", nil).ID)
	}
	if _, err := s.CreateBanner(ctx, testActor, "sha", "", "NONE", nil); !errors.Is(err, ErrTooManyBanners) {
		t.Fatalf("11th: %v", err)
	}
	off, on := false, true
	if b, err := s.PatchBanner(ctx, testActor, ids[0], BannerPatch{Active: &off}); err != nil || b.Active {
		t.Fatalf("deactivate: %+v %v", b, err)
	}
	mustBanner(t, s, "NONE", nil)
	if _, err := s.PatchBanner(ctx, testActor, ids[0], BannerPatch{Active: &on}); !errors.Is(err, ErrTooManyBanners) {
		t.Fatalf("reactivate: %v", err)
	}
	// already active at the cap: re-sending active=true is not a new activation
	if _, err := s.PatchBanner(ctx, testActor, ids[1], BannerPatch{Active: &on}); err != nil {
		t.Fatalf("active stays active: %v", err)
	}
}

func TestBanners_PatchPosition(t *testing.T) {
	s := OpenTest(t)
	ctx := context.Background()
	a, b, c := mustBanner(t, s, "NONE", nil), mustBanner(t, s, "NONE", nil), mustBanner(t, s, "NONE", nil)
	zero, far := 0, 99
	got, err := s.PatchBanner(ctx, testActor, c.ID, BannerPatch{Position: &zero})
	if err != nil || got.Position != 0 {
		t.Fatalf("%+v %v", got, err)
	}
	wantOrder(t, s, c.ID, a.ID, b.ID)
	if _, err := s.PatchBanner(ctx, testActor, c.ID, BannerPatch{Position: &far}); err != nil {
		t.Fatal(err)
	}
	wantOrder(t, s, a.ID, b.ID, c.ID)
	if err := s.DeleteBanner(ctx, testActor, a.ID); err != nil {
		t.Fatal(err)
	}
	wantOrder(t, s, b.ID, c.ID)
	if err := s.DeleteBanner(ctx, testActor, a.ID); !errors.Is(err, ErrNotFound) {
		t.Fatalf("delete gone: %v", err)
	}
	if _, err := s.PatchBanner(ctx, testActor, a.ID, BannerPatch{Position: &zero}); !errors.Is(err, ErrNotFound) {
		t.Fatalf("patch gone: %v", err)
	}
}

func TestBanners_PatchLink(t *testing.T) {
	s := OpenTest(t)
	ctx := context.Background()
	cat := mustCat(t, s)
	p := mustProd(t, s, cat.ID, nil)
	b := mustBanner(t, s, "NONE", nil)
	got, err := s.PatchBanner(ctx, testActor, b.ID, BannerPatch{LinkKind: str("PRODUCT"), LinkID: &p.ID, Title: str(" Sale ")})
	if err != nil || got.LinkKind != "PRODUCT" || *got.LinkID != p.ID || got.Title != "Sale" {
		t.Fatalf("%+v %v", got, err)
	}
	if _, err := s.PatchBanner(ctx, testActor, b.ID, BannerPatch{LinkKind: str("CATEGORY")}); !errors.Is(err, ErrBadLink) {
		t.Fatalf("kind without matching id: %v", err)
	}
	// a target that has since gone must not block other edits
	if err := s.DeleteProduct(ctx, testActor, p.ID); err != nil {
		t.Fatal(err)
	}
	off := false
	if got, err = s.PatchBanner(ctx, testActor, b.ID, BannerPatch{Active: &off}); err != nil || got.LinkLabel != nil || got.LinkID == nil {
		t.Fatalf("dead target: %+v %v", got, err)
	}
	if got, err = s.PatchBanner(ctx, testActor, b.ID, BannerPatch{ClearLink: true}); err != nil || got.LinkKind != "NONE" || got.LinkID != nil {
		t.Fatalf("clear: %+v %v", got, err)
	}
}

func TestBanners_Public(t *testing.T) {
	s := OpenTest(t)
	ctx := context.Background()
	good := pubCat(t, s, "Good", 0, false)
	hidden := pubCat(t, s, "Hidden", 1, true)
	empty := pubCat(t, s, "Empty", 2, false)
	p := mustProd(t, s, good.ID, nil)
	hiddenProd := mustProd(t, s, good.ID, func(p *Product) { p.IsHidden = true })
	inHidden := mustProd(t, s, hidden.ID, nil)
	mustProd(t, s, empty.ID, func(p *Product) { p.IsHidden = true })
	gone := mustProd(t, s, good.ID, nil)

	links := []struct {
		kind string
		id   *string
		want string
	}{
		{"NONE", nil, ""},
		{"CATEGORY", &good.ID, "?c=" + good.ID},
		{"PRODUCT", &p.ID, "?p=" + p.ID},
		{"PRODUCT", &hiddenProd.ID, ""},
		{"PRODUCT", &gone.ID, ""},
		{"PRODUCT", &inHidden.ID, ""},
		{"CATEGORY", &hidden.ID, ""},
		{"CATEGORY", &empty.ID, ""},
	}
	for _, l := range links {
		mustBanner(t, s, l.kind, l.id)
	}
	off := false
	if _, err := s.PatchBanner(ctx, testActor, mustBanner(t, s, "NONE", nil).ID, BannerPatch{Active: &off}); err != nil {
		t.Fatal(err)
	}
	if err := s.DeleteProduct(ctx, testActor, gone.ID); err != nil {
		t.Fatal(err)
	}
	got, err := s.PublicBanners(ctx)
	if err != nil {
		t.Fatal(err)
	}
	if len(got) != len(links) {
		t.Fatalf("%d public banners, want %d", len(got), len(links))
	}
	for i, l := range links {
		if got[i].Href != l.want || got[i].Sha != "sha" {
			t.Errorf("[%d] %s: %+v, want href %q", i, l.kind, got[i], l.want)
		}
	}
}
