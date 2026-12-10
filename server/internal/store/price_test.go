package store

import (
	"context"
	"errors"
	"testing"
)

func seqOf(t *testing.T, s *Store) (n int64) {
	t.Helper()
	if err := s.db.QueryRow(`SELECT value FROM counters WHERE name = 'seq'`).Scan(&n); err != nil {
		t.Fatal(err)
	}
	return
}

func histLen(t *testing.T, s *Store, id string) (n int) {
	t.Helper()
	if err := s.db.QueryRow(`SELECT count(*) FROM price_changes WHERE product_id = ?`, id).Scan(&n); err != nil {
		t.Fatal(err)
	}
	return
}

func TestSetPrice_OK(t *testing.T) {
	s, ctx := OpenTest(t), context.Background()
	p := mustProd(t, s, mustCat(t, s).ID, nil)
	before := seqOf(t, s)
	out, err := s.SetPrice(ctx, testActor, p.ID, 5500, 4900)
	if err != nil || out.PricePaise != 5500 || out.Seq != before+1 || seqOf(t, s) != before+1 {
		t.Fatalf("%+v %v", out, err)
	}
	h, _ := s.PriceHistory(ctx, p.ID)
	if len(h) != 2 || h[0].OldPaise == nil || *h[0].OldPaise != 4900 || h[0].NewPaise != 5500 || h[0].ChangedBy != testActor.ID {
		t.Fatalf("%+v", h)
	}
}

func TestSetPrice_StaleBase(t *testing.T) {
	s, ctx := OpenTest(t), context.Background()
	p := mustProd(t, s, mustCat(t, s).ID, nil)
	if _, err := s.db.Exec(`INSERT INTO users (id, google_sub, email, display_name, role, status, created_at) VALUES ('papa','g','p@x','Papa','OWNER','ACTIVE','2026-01-01T00:00:00.000000000Z')`); err != nil {
		t.Fatal(err)
	}
	if _, err := s.SetPrice(ctx, Actor{ID: "papa", Kind: "user"}, p.ID, 5500, 4900); err != nil {
		t.Fatal(err)
	}
	seq := seqOf(t, s)
	_, err := s.SetPrice(ctx, testActor, p.ID, 6000, 4900)
	var pc *PriceConflict
	if !errors.As(err, &pc) || pc.CurrentPaise != 5500 || pc.ChangedBy != "Papa" || pc.ChangedAt.IsZero() {
		t.Fatalf("%v", err)
	}
	if got, _ := s.GetProduct(ctx, p.ID); got.PricePaise != 5500 || histLen(t, s, p.ID) != 2 || seqOf(t, s) != seq {
		t.Fatalf("conflict wrote something: %+v hist=%d seq=%d want %d", got, histLen(t, s, p.ID), seqOf(t, s), seq)
	}
}

func TestSetPrice_SameAsCurrent(t *testing.T) {
	s, ctx := OpenTest(t), context.Background()
	p := mustProd(t, s, mustCat(t, s).ID, nil)
	seq := seqOf(t, s)
	for _, base := range []int64{4900, 1234} { // even a stale base: the wanted end state already holds
		out, err := s.SetPrice(ctx, testActor, p.ID, 4900, base)
		if err != nil || out.PricePaise != 4900 || out.Seq != p.Seq {
			t.Fatalf("%+v %v", out, err)
		}
	}
	if histLen(t, s, p.ID) != 1 || seqOf(t, s) != seq {
		t.Fatalf("hist=%d seq=%d want %d", histLen(t, s, p.ID), seqOf(t, s), seq)
	}
}

func TestSetPrice_Errors(t *testing.T) {
	s, ctx := OpenTest(t), context.Background()
	p := mustProd(t, s, mustCat(t, s).ID, nil)
	if _, err := s.SetPrice(ctx, testActor, NewTestID(), 1, 1); !errors.Is(err, ErrNotFound) {
		t.Fatalf("missing: %v", err)
	}
	if _, err := s.SetPrice(ctx, testActor, p.ID, -1, 4900); !errors.As(err, new(ErrValidation)) {
		t.Fatalf("range: %v", err)
	}
	if err := s.DeleteProduct(ctx, testActor, p.ID); err != nil {
		t.Fatal(err)
	}
	if _, err := s.SetPrice(ctx, testActor, p.ID, 5500, 4900); !errors.Is(err, ErrDeleted) {
		t.Fatalf("deleted: %v", err)
	}
}

func TestPriceHistory_Order(t *testing.T) {
	s, ctx := OpenTest(t), context.Background()
	p := mustProd(t, s, mustCat(t, s).ID, nil)
	s.SetPrice(ctx, testActor, p.ID, 5500, 4900)
	s.SetPrice(ctx, testActor, p.ID, 6000, 5500)
	h, err := s.PriceHistory(ctx, p.ID)
	if err != nil || len(h) != 3 || h[0].NewPaise != 6000 || h[1].NewPaise != 5500 || h[2].NewPaise != 4900 || h[2].OldPaise != nil {
		t.Fatalf("%+v %v", h, err)
	}
	if _, err := s.PriceHistory(ctx, NewTestID()); !errors.Is(err, ErrNotFound) {
		t.Fatalf("missing product: %v", err)
	}
}
