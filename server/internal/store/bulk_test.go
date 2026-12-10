package store

import (
	"context"
	"errors"
	"testing"
)

func TestNewPrice(t *testing.T) {
	for _, c := range []struct {
		old  int64
		mode string
		amt  int64
		to   int64
		want int64
	}{
		{1200, "ADD_PERCENT", 5, 100, 1300},
		{1200, "ADD_PERCENT", 5, 500, 1500},
		{1200, "ADD_PERCENT", 5, 1000, 2000},
		{1200, "ADD_RUPEES", 3, 100, 1500},
		{1200, "ADD_PERCENT", -5, 100, 1100},
		{300, "ADD_PERCENT", -90, 500, 0},
		{1250, "ADD_PERCENT", 0, 100, 1250},
		{1250, "ADD_RUPEES", -50, 100, 0},
	} {
		if got := NewPrice(c.old, BulkRequest{Mode: c.mode, Amount: c.amt, RoundTo: c.to}); got != c.want {
			t.Errorf("NewPrice(%d, %s %d, %d) = %d, want %d", c.old, c.mode, c.amt, c.to, got, c.want)
		}
	}
}

func bulkSetup(t *testing.T, s *Store) (cat Category, a, b Product) {
	cat = mustCat(t, s)
	a = mustProd(t, s, cat.ID, func(p *Product) { p.NameEN = "A"; p.PricePaise = 1200 })
	b = mustProd(t, s, cat.ID, func(p *Product) { p.NameEN = "B"; p.PricePaise = 1250; p.IsHidden = true })
	return
}

func TestBulk_PreviewEqualsApply(t *testing.T) {
	s, ctx := OpenTest(t), context.Background()
	cat, a, b := bulkSetup(t, s)
	zero := mustProd(t, s, cat.ID, func(p *Product) { p.NameEN = "C"; p.PricePaise = 0 }) // 0 + 5% = 0: unchanged, skipped
	gone := mustProd(t, s, cat.ID, func(p *Product) { p.NameEN = "D"; p.PricePaise = 1000 })
	if err := s.DeleteProduct(ctx, testActor, gone.ID); err != nil {
		t.Fatal(err)
	}
	r := BulkRequest{CategoryID: cat.ID, Mode: "ADD_PERCENT", Amount: 5, RoundTo: 100}
	lines, err := s.BulkPreview(ctx, r)
	if err != nil || len(lines) != 2 || lines[0].ProductID != a.ID || lines[0].Name != "A" || lines[0].OldPaise != 1200 || lines[0].NewPaise != 1300 ||
		lines[1].ProductID != b.ID || lines[1].NewPaise != 1400 { // 1250*1.05 = 1312.5 -> ceil to rupee 1400
		t.Fatalf("%+v %v", lines, err)
	}
	if _, changed, err := s.BulkApply(ctx, testActor, r); err != nil || changed != 2 {
		t.Fatalf("changed=%d %v", changed, err)
	}
	for _, l := range lines {
		if p, _ := s.GetProduct(ctx, l.ProductID); p.PricePaise != l.NewPaise {
			t.Errorf("%s = %d, preview said %d", l.Name, p.PricePaise, l.NewPaise)
		}
	}
	if p, _ := s.GetProduct(ctx, zero.ID); p.PricePaise != 0 || histLen(t, s, zero.ID) != 1 {
		t.Errorf("unchanged product touched: %+v", p)
	}
	if p, _ := s.GetProduct(ctx, gone.ID); p.PricePaise != 1000 {
		t.Errorf("deleted product changed: %+v", p)
	}
}

func TestBulk_ApplyWritesHistory(t *testing.T) {
	s, ctx := OpenTest(t), context.Background()
	cat, a, b := bulkSetup(t, s)
	before := seqOf(t, s)
	id, changed, err := s.BulkApply(ctx, testActor, BulkRequest{CategoryID: cat.ID, Mode: "ADD_RUPEES", Amount: 3, RoundTo: 100})
	if err != nil || changed != 2 || id == "" || seqOf(t, s) != before+2 {
		t.Fatalf("%q %d %v seq %d->%d", id, changed, err, before, seqOf(t, s))
	}
	seqs := map[int64]bool{}
	for _, c := range []struct {
		p    Product
		want int64
	}{{a, 1500}, {b, 1600}} { // 1250 + 300 = 1550, rounded up to the rupee
		p := c.p
		got, _ := s.GetProduct(ctx, p.ID)
		seqs[got.Seq] = true
		h, _ := s.PriceHistory(ctx, p.ID)
		if len(h) != 2 || h[0].BulkID == nil || *h[0].BulkID != id || *h[0].OldPaise != p.PricePaise || h[0].NewPaise != c.want || h[0].ChangedBy != testActor.ID {
			t.Fatalf("%+v", h)
		}
	}
	if len(seqs) != 2 {
		t.Fatalf("products share a seq: %v", seqs)
	}
}

func TestBulk_Rejects(t *testing.T) {
	s, ctx := OpenTest(t), context.Background()
	cat, _, _ := bulkSetup(t, s)
	for _, r := range []BulkRequest{
		{CategoryID: cat.ID, Mode: "MUL", Amount: 1, RoundTo: 100},
		{CategoryID: cat.ID, Mode: "ADD_PERCENT", Amount: 1001, RoundTo: 100},
		{CategoryID: cat.ID, Mode: "ADD_PERCENT", Amount: -101, RoundTo: 100},
		{CategoryID: cat.ID, Mode: "ADD_RUPEES", Amount: 1, RoundTo: 50},
		{CategoryID: cat.ID, Mode: "ADD_RUPEES", Amount: 2_000_000, RoundTo: 100}, // over the price cap
		{CategoryID: cat.ID, Mode: "ADD_RUPEES", Amount: 999_999, RoundTo: 100},   // new price over the cap
		{CategoryID: cat.ID, Mode: "ADD_RUPEES", Amount: 0, RoundTo: 100},         // nothing changes
	} {
		seq := seqOf(t, s)
		if _, _, err := s.BulkApply(ctx, testActor, r); !errors.As(err, new(ErrValidation)) || seqOf(t, s) != seq {
			t.Errorf("%+v: %v", r, err)
		}
	}
	if _, err := s.BulkPreview(ctx, BulkRequest{CategoryID: NewTestID(), Mode: "ADD_RUPEES", Amount: 1, RoundTo: 100}); !errors.Is(err, ErrNotFound) {
		t.Errorf("missing category: %v", err)
	}
}
