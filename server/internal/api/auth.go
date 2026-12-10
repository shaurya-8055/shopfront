package api

import (
	"encoding/json"
	"errors"
	"log/slog"
	"net/http"

	"github.com/shaurya-8055/shopfront/server/internal/store"
)

func decodeJSON(w http.ResponseWriter, r *http.Request, v any) bool {
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 1<<20)).Decode(v); err != nil {
		writeError(w, http.StatusUnprocessableEntity, "validation", "Request body must be valid JSON.", nil)
		return false
	}
	return true
}

// internalError logs err (never request data) and sends the generic 500.
func internalError(w http.ResponseWriter, err error) {
	slog.Error("internal error", "err", err)
	writeError(w, http.StatusInternalServerError, "internal", "Something went wrong.", nil)
}

func (a *app) googleSignIn(w http.ResponseWriter, r *http.Request) {
	var in struct {
		IDToken string `json:"id_token"`
	}
	if !decodeJSON(w, r, &in) {
		return
	}
	id, err := a.d.Verifier.Verify(r.Context(), in.IDToken)
	if err != nil || !id.EmailVerified || id.Email == "" {
		unauthenticated(w)
		return
	}
	now := a.d.Now()
	u, err := a.d.Store.UpsertGoogleUser(r.Context(), id, a.d.Config.AdminEmail, now)
	if err != nil {
		internalError(w, err)
		return
	}
	switch u.Status {
	case "PENDING":
		writeError(w, http.StatusForbidden, "pending_approval", "Your account is waiting for approval.", nil)
	case "DISABLED":
		writeError(w, http.StatusForbidden, "disabled", "Your account has been disabled.", nil)
	default:
		token, err := a.d.Store.CreateSession(r.Context(), u.ID, now)
		if err != nil {
			internalError(w, err)
			return
		}
		writeJSON(w, http.StatusOK, map[string]any{"session_token": token, "user": u})
	}
}

func (a *app) logout(w http.ResponseWriter, r *http.Request) {
	if err := a.d.Store.RevokeSession(r.Context(), bearer(r)); err != nil {
		internalError(w, err)
		return
	}
	w.WriteHeader(http.StatusNoContent)
}

func (a *app) me(w http.ResponseWriter, r *http.Request) {
	// the guard just authenticated this user, so the lookup only fails if the DB does
	u, err := a.d.Store.UserBySession(r.Context(), bearer(r), a.d.Now())
	if err != nil {
		internalError(w, err)
		return
	}
	writeJSON(w, http.StatusOK, u)
}

func (a *app) listUsers(w http.ResponseWriter, r *http.Request) {
	users, err := a.d.Store.ListUsers(r.Context())
	if err != nil {
		internalError(w, err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"users": users})
}

func (a *app) patchUser(w http.ResponseWriter, r *http.Request) {
	var in struct{ Status, Role *string }
	if !decodeJSON(w, r, &in) {
		return
	}
	var status, role string
	if in.Status != nil {
		status = *in.Status
		if status != "PENDING" && status != "ACTIVE" && status != "DISABLED" {
			writeError(w, 422, "validation", "status must be PENDING, ACTIVE or DISABLED.", nil)
			return
		}
	}
	if in.Role != nil {
		role = *in.Role
		if role != "OWNER" && role != "ADMIN" {
			writeError(w, 422, "validation", "role must be OWNER or ADMIN.", nil)
			return
		}
	}
	if status == "" && role == "" {
		writeError(w, 422, "validation", "Give a status or a role to change.", nil)
		return
	}
	id := r.PathValue("id")
	if id == actorFrom(r).ID && ((status != "" && status != "ACTIVE") || (role != "" && role != "ADMIN")) {
		writeError(w, 422, "validation", "You can't disable or demote your own account.", nil)
		return
	}
	u, err := a.d.Store.SetUser(r.Context(), id, status, role)
	if errors.Is(err, store.ErrNotFound) {
		writeError(w, http.StatusNotFound, "not_found", "No such user.", nil)
		return
	}
	if err != nil {
		internalError(w, err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"user": u})
}
