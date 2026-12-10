package store

import (
	"context"
	"errors"
	"testing"
	"time"

	"github.com/shaurya-8055/shopfront/server/internal/auth"
)

var t0 = time.Date(2026, 12, 10, 9, 0, 0, 0, time.UTC)

func TestUpsertGoogleUser(t *testing.T) {
	s, ctx := OpenTest(t), context.Background()
	a, err := s.UpsertGoogleUser(ctx, auth.Identity{Sub: "1", Email: "Boss@x.com", Name: "Boss"}, "boss@X.com", t0)
	if err != nil || a.Role != "ADMIN" || a.Status != "ACTIVE" {
		t.Fatalf("admin = %+v, %v", a, err)
	}
	o, _ := s.UpsertGoogleUser(ctx, auth.Identity{Sub: "2", Email: "m@x.com", Name: "Mum"}, "boss@x.com", t0)
	if o.Role != "OWNER" || o.Status != "PENDING" {
		t.Fatalf("owner = %+v", o)
	}
	if _, err := s.SetUser(ctx, o.ID, "ACTIVE", ""); err != nil {
		t.Fatal(err)
	}
	o2, _ := s.UpsertGoogleUser(ctx, auth.Identity{Sub: "2", Email: "new@x.com", Name: "Mummy"}, "boss@x.com", t0)
	if o2.ID != o.ID || o2.Email != "new@x.com" || o2.DisplayName != "Mummy" || o2.Status != "ACTIVE" {
		t.Fatalf("re-sign-in = %+v", o2)
	}
}

func TestSessionLifecycle(t *testing.T) {
	s, ctx := OpenTest(t), context.Background()
	u, _ := s.UpsertGoogleUser(ctx, auth.Identity{Sub: "1", Email: "a@x.com"}, "a@x.com", t0)
	tok, err := s.CreateSession(ctx, u.ID, t0)
	if err != nil {
		t.Fatal(err)
	}
	var stored string
	s.db.QueryRow(`SELECT token_hash FROM sessions`).Scan(&stored)
	if stored == tok || stored != HashToken(tok) {
		t.Fatal("token must be stored hashed")
	}
	if got, err := s.UserBySession(ctx, tok, t0.Add(time.Hour)); err != nil || got.ID != u.ID {
		t.Fatalf("got %+v, %v", got, err)
	}
	if _, err := s.UserBySession(ctx, tok, t0.Add(91*24*time.Hour)); !errors.Is(err, ErrUnauthenticated) {
		t.Fatalf("expired: %v", err)
	}
	s.RevokeSession(ctx, tok)
	if _, err := s.UserBySession(ctx, tok, t0); !errors.Is(err, ErrUnauthenticated) {
		t.Fatalf("revoked: %v", err)
	}
}

func TestDeviceByToken(t *testing.T) {
	s, ctx := OpenTest(t), context.Background()
	tok := CreateTestDevice(t, s, "Counter")
	if d, err := s.DeviceByToken(ctx, tok); err != nil || d.Name != "Counter" {
		t.Fatalf("got %+v, %v", d, err)
	}
	if _, err := s.DeviceByToken(ctx, "d_nope"); !errors.Is(err, ErrUnauthenticated) {
		t.Fatalf("unknown: %v", err)
	}
	s.db.Exec(`UPDATE devices SET revoked_at = 'x'`)
	if _, err := s.DeviceByToken(ctx, tok); !errors.Is(err, ErrUnauthenticated) {
		t.Fatalf("revoked: %v", err)
	}
}
