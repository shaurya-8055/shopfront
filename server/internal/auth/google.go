// Package auth verifies Google ID tokens.
package auth

import (
	"context"
	"errors"

	"google.golang.org/api/idtoken"
)

type Identity struct {
	Sub, Email, Name string
	EmailVerified    bool
}

type Verifier interface {
	Verify(ctx context.Context, idToken string) (Identity, error)
}

type googleVerifier struct{ clientIDs []string }

func NewGoogleVerifier(clientIDs []string) Verifier { return googleVerifier{clientIDs} }

// Verify accepts a token minted for any of the configured client IDs (web + Android).
func (g googleVerifier) Verify(ctx context.Context, idToken string) (Identity, error) {
	for _, aud := range g.clientIDs {
		p, err := idtoken.Validate(ctx, idToken, aud)
		if err != nil {
			continue
		}
		email, _ := p.Claims["email"].(string)
		name, _ := p.Claims["name"].(string)
		verified, _ := p.Claims["email_verified"].(bool)
		return Identity{Sub: p.Subject, Email: email, Name: name, EmailVerified: verified}, nil
	}
	return Identity{}, errors.New("invalid Google ID token")
}
