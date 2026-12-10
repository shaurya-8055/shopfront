package store

import (
	"context"
	"crypto/rand"
	"crypto/sha256"
	"database/sql"
	"encoding/base64"
	"encoding/hex"
	"errors"
	"strings"
	"time"

	"github.com/shaurya-8055/shopfront/server/internal/auth"
)

const sessionTTL = 90 * 24 * time.Hour

var (
	ErrNotFound        = errors.New("not found")
	ErrUnauthenticated = errors.New("unauthenticated")
	ErrPending         = errors.New("pending approval")
	ErrDisabled        = errors.New("disabled")
)

type User struct {
	ID          string `json:"id"`
	Email       string `json:"email"`
	DisplayName string `json:"display_name"`
	Role        string `json:"role"`
	Status      string `json:"status"`
}

type Device struct{ ID, Kind, Name, PinHash string }

// Actor is who performed a request; store writes record it.
type Actor struct{ ID, Kind, Role, Name string } // Kind: "user" | "device"

// fixed-width so string comparison in SQL orders correctly
func ts(t time.Time) string { return t.UTC().Format("2006-01-02T15:04:05.000000000Z") }

func randomString(n int) string {
	b := make([]byte, n)
	rand.Read(b) // never fails in Go 1.24+
	return base64.RawURLEncoding.EncodeToString(b)
}

// newID returns a random canonical lowercase UUIDv7.
func newID() string {
	var b [16]byte
	rand.Read(b[:])
	ms := uint64(time.Now().UnixMilli())
	for i := 0; i < 6; i++ {
		b[i] = byte(ms >> (8 * (5 - i)))
	}
	b[6] = 0x70 | b[6]&0x0f
	b[8] = 0x80 | b[8]&0x3f
	h := hex.EncodeToString(b[:])
	return h[:8] + "-" + h[8:12] + "-" + h[12:16] + "-" + h[16:20] + "-" + h[20:]
}

// NewToken returns "<prefix>" + 32 random bytes base64url.
func NewToken(prefix string) string { return prefix + randomString(32) }

// HashToken is the SHA-256 hex stored in the DB instead of the token.
func HashToken(token string) string {
	h := sha256.Sum256([]byte(token))
	return hex.EncodeToString(h[:])
}

const userCols = "id, email, display_name, role, status"

func scanUser(r interface{ Scan(...any) error }) (User, error) {
	var u User
	err := r.Scan(&u.ID, &u.Email, &u.DisplayName, &u.Role, &u.Status)
	if errors.Is(err, sql.ErrNoRows) {
		err = ErrNotFound
	}
	return u, err
}

// UpsertGoogleUser creates the user on first sign-in (ADMIN/ACTIVE for adminEmail, else OWNER/PENDING);
// later sign-ins refresh email and name only.
func (s *Store) UpsertGoogleUser(ctx context.Context, id auth.Identity, adminEmail string, now time.Time) (User, error) {
	role, status := "OWNER", "PENDING"
	if strings.EqualFold(id.Email, adminEmail) {
		role, status = "ADMIN", "ACTIVE"
	}
	return scanUser(s.db.QueryRowContext(ctx,
		`INSERT INTO users (id, google_sub, email, display_name, role, status, created_at)
		 VALUES (?, ?, ?, ?, ?, ?, ?)
		 ON CONFLICT(google_sub) DO UPDATE SET email = excluded.email, display_name = excluded.display_name
		 RETURNING `+userCols,
		randomString(16), id.Sub, id.Email, id.Name, role, status, ts(now)))
}

func (s *Store) CreateSession(ctx context.Context, userID string, now time.Time) (string, error) {
	token := NewToken("s_")
	_, err := s.db.ExecContext(ctx,
		`INSERT INTO sessions (id, user_id, token_hash, created_at, expires_at) VALUES (?, ?, ?, ?, ?)`,
		randomString(16), userID, HashToken(token), ts(now), ts(now.Add(sessionTTL)))
	return token, err
}

// UserBySession returns ErrUnauthenticated for unknown/expired/revoked sessions,
// ErrPending / ErrDisabled when the user may not act yet / any more.
func (s *Store) UserBySession(ctx context.Context, token string, now time.Time) (User, error) {
	u, err := scanUser(s.db.QueryRowContext(ctx,
		`SELECT u.id, u.email, u.display_name, u.role, u.status FROM sessions s JOIN users u ON u.id = s.user_id
		 WHERE s.token_hash = ? AND s.revoked_at IS NULL AND s.expires_at > ?`, HashToken(token), ts(now)))
	if errors.Is(err, ErrNotFound) {
		return User{}, ErrUnauthenticated
	}
	if err != nil {
		return User{}, err
	}
	switch u.Status {
	case "PENDING":
		return u, ErrPending
	case "DISABLED":
		return u, ErrDisabled
	}
	return u, nil
}

func (s *Store) RevokeSession(ctx context.Context, token string) error {
	_, err := s.db.ExecContext(ctx,
		`UPDATE sessions SET revoked_at = ? WHERE token_hash = ? AND revoked_at IS NULL`,
		ts(time.Now()), HashToken(token))
	return err
}

// DeviceByToken returns ErrUnauthenticated for unknown or revoked device tokens.
func (s *Store) DeviceByToken(ctx context.Context, token string) (Device, error) {
	var d Device
	err := s.db.QueryRowContext(ctx,
		`SELECT id, kind, name, pin_hash FROM devices WHERE token_hash = ? AND revoked_at IS NULL`,
		HashToken(token)).Scan(&d.ID, &d.Kind, &d.Name, &d.PinHash)
	if errors.Is(err, sql.ErrNoRows) {
		err = ErrUnauthenticated
	}
	return d, err
}

// TouchDevice sets last_seen_at unless it was already set within the last minute.
func (s *Store) TouchDevice(ctx context.Context, id string, now time.Time) error {
	_, err := s.db.ExecContext(ctx,
		`UPDATE devices SET last_seen_at = ? WHERE id = ? AND (last_seen_at IS NULL OR last_seen_at < ?)`,
		ts(now), id, ts(now.Add(-time.Minute)))
	return err
}

func (s *Store) ListUsers(ctx context.Context) ([]User, error) {
	rows, err := s.db.QueryContext(ctx, `SELECT `+userCols+` FROM users ORDER BY created_at`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	users := []User{}
	for rows.Next() {
		u, err := scanUser(rows)
		if err != nil {
			return nil, err
		}
		users = append(users, u)
	}
	return users, rows.Err()
}

// SetUser changes status and/or role; an empty argument leaves that field alone.
func (s *Store) SetUser(ctx context.Context, id, status, role string) (User, error) {
	return scanUser(s.db.QueryRowContext(ctx,
		`UPDATE users SET status = COALESCE(NULLIF(?, ''), status), role = COALESCE(NULLIF(?, ''), role)
		 WHERE id = ? RETURNING `+userCols, status, role, id))
}
