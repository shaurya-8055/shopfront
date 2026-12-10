package store

import (
	"context"
	"encoding/json"
	"errors"
	"testing"
)

var testActor = Actor{ID: "u1", Kind: "user", Role: "ADMIN", Name: "Asha"}

func mustCat(t *testing.T, s *Store) Category {
	t.Helper()
	c, err := s.CreateCategory(context.Background(), testActor, Category{ID: NewTestID(), NameEN: "Pens", DisplayStyle: "TILES"})
	if err != nil {
		t.Fatal(err)
	}
	return c
}

func mustProd(t *testing.T, s *Store, cat string, mut func(*Product)) Product {
	t.Helper()
	p := Product{ID: NewTestID(), CategoryID: cat, NameEN: "Blue pen", PricePaise: 4900, Unit: "PIECE"}
	if mut != nil {
		mut(&p)
	}
	out, err := s.CreateProduct(context.Background(), testActor, p)
	if err != nil {
		t.Fatal(err)
	}
	return out
}

func str(s string) *string { return &s }
func i64(v int64) *int64   { return &v }

func TestCreateProduct_WritesPriceHistory(t *testing.T) {
	s := OpenTest(t)
	p := mustProd(t, s, mustCat(t, s).ID, nil)
	rows, err := s.db.Query("SELECT old_paise, new_paise, changed_by FROM price_changes WHERE product_id = ?", p.ID)
	if err != nil {
		t.Fatal(err)
	}
	defer rows.Close()
	n := 0
	for rows.Next() {
		var old *int64
		var nw int64
		var by string
		rows.Scan(&old, &nw, &by)
		if old != nil || nw != 4900 || by != "u1" {
			t.Fatalf("row = %v %d %s", old, nw, by)
		}
		n++
	}
	if n != 1 {
		t.Fatalf("%d price_changes rows, want 1", n)
	}
}

func TestDuplicateBarcode(t *testing.T) {
	s := OpenTest(t)
	ctx := context.Background()
	cat := mustCat(t, s).ID
	a := mustProd(t, s, cat, func(p *Product) { p.Barcode = str("8901234567890") })
	dup := Product{ID: NewTestID(), CategoryID: cat, NameEN: "B", PricePaise: 100, Unit: "PIECE", Barcode: str("8901234567890")}
	if _, err := s.CreateProduct(ctx, testActor, dup); !errors.Is(err, ErrDuplicateBarcode) {
		t.Fatalf("err = %v", err)
	}
	if got, _ := s.GetProduct(ctx, a.ID); got.Seq != a.Seq || got.Deleted {
		t.Fatalf("A changed: %+v", got)
	}
	if err := s.DeleteProduct(ctx, testActor, a.ID); err != nil {
		t.Fatal(err)
	}
	if _, err := s.CreateProduct(ctx, testActor, dup); err != nil {
		t.Fatalf("after delete: %v", err)
	}
}

func TestPatchProduct_OnlyGivenFields(t *testing.T) {
	s := OpenTest(t)
	ctx := context.Background()
	p := mustProd(t, s, mustCat(t, s).ID, func(p *Product) { p.MrpPaise = i64(5000); p.StockQty = i64(7) })
	got, err := s.PatchProduct(ctx, testActor, p.ID, ProductPatch{NameEN: str("Gel pen"), Set: map[string]bool{"name_en": true}})
	if err != nil || got.NameEN != "Gel pen" || got.PricePaise != 4900 || *got.MrpPaise != 5000 || *got.StockQty != 7 {
		t.Fatalf("%+v %v", got, err)
	}
	got, err = s.PatchProduct(ctx, testActor, p.ID, ProductPatch{Set: map[string]bool{"mrp_paise": true}})
	if err != nil || got.MrpPaise != nil || got.NameEN != "Gel pen" {
		t.Fatalf("%+v %v", got, err)
	}
	if _, err = s.PatchProduct(ctx, testActor, p.ID, ProductPatch{Set: map[string]bool{"name_en": true}}); !errors.As(err, new(ErrValidation)) {
		t.Fatalf("null name_en: %v", err)
	}
	if _, err = s.PatchProduct(ctx, testActor, p.ID, ProductPatch{}); !errors.As(err, new(ErrValidation)) {
		t.Fatalf("empty patch: %v", err)
	}
}

// collect pages through the feed from 0, returning every change.
func collect(t *testing.T, s *Store, limit int) []Change {
	t.Helper()
	var all []Change
	since := int64(0)
	for {
		pg, err := s.Changes(context.Background(), since, limit)
		if err != nil {
			t.Fatal(err)
		}
		all = append(all, pg.Changes...)
		since = pg.Next
		if !pg.HasMore {
			return all
		}
	}
}

func TestChanges_OrderAndPaging(t *testing.T) {
	s := OpenTest(t)
	ctx := context.Background()
	c1 := mustCat(t, s)
	mustProd(t, s, c1.ID, nil)
	c2 := mustCat(t, s)
	mustProd(t, s, c2.ID, nil)
	mustProd(t, s, c1.ID, nil)

	pg, _ := s.Changes(ctx, 0, 2)
	if len(pg.Changes) != 2 || pg.Changes[0].Seq != 1 || pg.Changes[1].Seq != 2 || !pg.HasMore || pg.Next != 2 {
		t.Fatalf("%+v", pg)
	}
	all := collect(t, s, 2)
	if len(all) != 5 {
		t.Fatalf("%d changes, want 5", len(all))
	}
	for i, c := range all {
		if c.Seq != int64(i+1) {
			t.Fatalf("change %d has seq %d", i, c.Seq)
		}
	}
	if pg, _ = s.Changes(ctx, 5, 10); len(pg.Changes) != 0 || pg.Next != 5 || pg.HasMore {
		t.Fatalf("empty page %+v", pg)
	}
}

func TestChanges_Tombstone(t *testing.T) {
	s := OpenTest(t)
	ctx := context.Background()
	cat := mustCat(t, s)
	p := mustProd(t, s, cat.ID, nil) // seq 2
	mustProd(t, s, cat.ID, nil)      // seq 3
	if err := s.DeleteProduct(ctx, testActor, p.ID); err != nil {
		t.Fatal(err)
	}
	pg, _ := s.Changes(ctx, 3, 10)
	if len(pg.Changes) != 1 || pg.Changes[0].Kind != "product" || pg.Changes[0].Seq != 4 {
		t.Fatalf("%+v", pg)
	}
	var row map[string]any
	json.Unmarshal(pg.Changes[0].Data, &row)
	if row["id"] != p.ID || row["deleted"] != true {
		t.Fatalf("row = %v", row)
	}
}

func TestChanges_HindiRoundTrip(t *testing.T) {
	s := OpenTest(t)
	hi := "नीला पेन"
	mustProd(t, s, mustCat(t, s).ID, func(p *Product) { p.NameHI = &hi })
	all := collect(t, s, 10)
	var row struct {
		NameHI string `json:"name_hi"`
	}
	json.Unmarshal(all[1].Data, &row)
	if row.NameHI != hi {
		t.Fatalf("got %q", row.NameHI)
	}
}
