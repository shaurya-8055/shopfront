package store

import (
	"context"
	"errors"
	"strings"
	"testing"
)

func testPhoto(product string) Photo {
	h := strings.Repeat("a", 64)
	return Photo{ID: NewTestID(), ProductID: product, Position: 0, ShaThumb: h, ShaMedium: h, ShaFull: h, Width: 800, Height: 600}
}

func TestPhoto_AddPatchDelete(t *testing.T) {
	s := OpenTest(t)
	ctx := context.Background()
	prod := mustProd(t, s, mustCat(t, s).ID, nil)

	ph, err := s.AddPhoto(ctx, testActor, testPhoto(prod.ID))
	if err != nil || ph.Seq == 0 || ph.CreatedAt == "" || ph.Deleted {
		t.Fatalf("%+v %v", ph, err)
	}
	if _, err := s.AddPhoto(ctx, testActor, Photo{ID: ph.ID, ProductID: prod.ID, ShaThumb: ph.ShaThumb, ShaMedium: ph.ShaMedium, ShaFull: ph.ShaFull, Width: 1, Height: 1}); !errors.Is(err, ErrAlreadyExists) {
		t.Fatalf("same id twice = %v", err)
	}
	two := 2
	up, err := s.PatchPhoto(ctx, testActor, ph.ID, PhotoPatch{Position: &two})
	if err != nil || up.Position != 2 || up.Seq <= ph.Seq {
		t.Fatalf("%+v %v", up, err)
	}
	if _, err := s.PatchPhoto(ctx, testActor, ph.ID, PhotoPatch{}); !errors.As(err, &ErrValidation{}) {
		t.Fatalf("empty patch = %v", err)
	}
	if err := s.DeletePhoto(ctx, testActor, ph.ID); err != nil {
		t.Fatal(err)
	}
	if err := s.DeletePhoto(ctx, testActor, ph.ID); !errors.Is(err, ErrDeleted) {
		t.Fatalf("delete twice = %v", err)
	}
	if _, err := s.PatchPhoto(ctx, testActor, ph.ID, PhotoPatch{Position: &two}); !errors.Is(err, ErrDeleted) {
		t.Fatalf("patch deleted = %v", err)
	}
	if err := s.DeletePhoto(ctx, testActor, NewTestID()); !errors.Is(err, ErrNotFound) {
		t.Fatalf("delete missing = %v", err)
	}
}

func TestAddPhoto_Rejects(t *testing.T) {
	s := OpenTest(t)
	ctx := context.Background()
	prod := mustProd(t, s, mustCat(t, s).ID, nil)
	if _, err := s.AddPhoto(ctx, testActor, testPhoto(NewTestID())); !errors.Is(err, ErrNotFound) {
		t.Fatalf("missing product = %v", err)
	}
	for name, mut := range map[string]func(*Photo){
		"id":         func(p *Photo) { p.ID = "nope" },
		"position":   func(p *Photo) { p.Position = 4 },
		"sha_thumb":  func(p *Photo) { p.ShaThumb = "../etc/passwd" },
		"sha_medium": func(p *Photo) { p.ShaMedium = strings.ToUpper(p.ShaMedium) },
		"sha_full":   func(p *Photo) { p.ShaFull = "" },
		"width":      func(p *Photo) { p.Width = 0 },
		"height":     func(p *Photo) { p.Height = 10001 },
	} {
		p := testPhoto(prod.ID)
		mut(&p)
		var ve ErrValidation
		if _, err := s.AddPhoto(ctx, testActor, p); !errors.As(err, &ve) || ve.Field != name {
			t.Errorf("%s: %v", name, err)
		}
	}
	if err := s.DeleteProduct(ctx, testActor, prod.ID); err != nil {
		t.Fatal(err)
	}
	if _, err := s.AddPhoto(ctx, testActor, testPhoto(prod.ID)); !errors.Is(err, ErrDeleted) {
		t.Fatalf("deleted product = %v", err)
	}
}
