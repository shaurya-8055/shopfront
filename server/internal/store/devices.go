package store

import (
	"context"
	"crypto/rand"
	"database/sql"
	"errors"
	"time"

	"github.com/shaurya-8055/shopfront/server/internal/auth"
)

const pairingTTL = 10 * time.Minute

// CreatePairingCode stores a one-time code (hashed) with the tablet's name and PIN hash.
// The plain code is returned once and never kept.
func (s *Store) CreatePairingCode(ctx context.Context, createdBy, name, pin string, now time.Time) (code string, expires time.Time, err error) {
	salt := make([]byte, 16)
	rand.Read(salt)
	code = randomString(16)
	expires = now.Add(pairingTTL)
	_, err = s.db.ExecContext(ctx,
		`INSERT INTO pairing_codes (code_hash, name, pin_hash, created_by, expires_at) VALUES (?, ?, ?, ?, ?)`,
		HashToken(code), name, auth.HashPIN(pin, salt), createdBy, ts(expires))
	return
}

type PairedDevice struct {
	ID, Token, Name, PinHash string
}

// RedeemPairingCode claims the code and creates the device in one transaction.
// Unknown, used and expired codes all give ErrNotFound.
func (s *Store) RedeemPairingCode(ctx context.Context, code string, now time.Time) (PairedDevice, error) {
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return PairedDevice{}, err
	}
	defer tx.Rollback()
	d := PairedDevice{ID: newID(), Token: NewToken("d_")}
	var createdBy string
	err = tx.QueryRowContext(ctx,
		`UPDATE pairing_codes SET used_at = ? WHERE code_hash = ? AND used_at IS NULL AND expires_at > ?
		 RETURNING name, pin_hash, created_by`, ts(now), HashToken(code), ts(now)).Scan(&d.Name, &d.PinHash, &createdBy)
	if errors.Is(err, sql.ErrNoRows) {
		return PairedDevice{}, ErrNotFound
	}
	if err != nil {
		return PairedDevice{}, err
	}
	if _, err = tx.ExecContext(ctx,
		`INSERT INTO devices (id, kind, name, token_hash, pin_hash, paired_by, created_at) VALUES (?, 'DISPLAY', ?, ?, ?, ?, ?)`,
		d.ID, d.Name, HashToken(d.Token), d.PinHash, createdBy, ts(now)); err != nil {
		return PairedDevice{}, err
	}
	return d, tx.Commit()
}

type DeviceRow struct {
	ID         string  `json:"id"`
	Kind       string  `json:"kind"`
	Name       string  `json:"name"`
	PairedBy   string  `json:"paired_by"`
	CreatedAt  string  `json:"created_at"`
	LastSeenAt *string `json:"last_seen_at"`
	RevokedAt  *string `json:"revoked_at"`
}

func (s *Store) ListDevices(ctx context.Context) ([]DeviceRow, error) {
	rows, err := s.db.QueryContext(ctx,
		`SELECT id, kind, name, paired_by, created_at, last_seen_at, revoked_at FROM devices ORDER BY created_at`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []DeviceRow{}
	for rows.Next() {
		var d DeviceRow
		if err := rows.Scan(&d.ID, &d.Kind, &d.Name, &d.PairedBy, &d.CreatedAt, &d.LastSeenAt, &d.RevokedAt); err != nil {
			return nil, err
		}
		out = append(out, d)
	}
	return out, rows.Err()
}

// RevokeDevice is idempotent: an already revoked device keeps its first revoked_at.
func (s *Store) RevokeDevice(ctx context.Context, id string, now time.Time) error {
	res, err := s.db.ExecContext(ctx, `UPDATE devices SET revoked_at = COALESCE(revoked_at, ?) WHERE id = ?`, ts(now), id)
	if err != nil {
		return err
	}
	if n, _ := res.RowsAffected(); n == 0 {
		return ErrNotFound
	}
	return nil
}
