package api

import (
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"slices"

	"github.com/shaurya-8055/shopfront/server/internal/store"
)

const maxBody = 1 << 20

func invalid(w http.ResponseWriter, field, msg string) {
	extra := map[string]any(nil)
	if field != "" {
		extra = map[string]any{"field": field}
	}
	writeError(w, http.StatusUnprocessableEntity, "validation", msg, extra)
}

// decodeBody reads a JSON object, rejects keys outside allowed (so a typo never silently does nothing)
// and decodes it into T. raw tells the caller which keys were present, and which were null.
func decodeBody[T any](w http.ResponseWriter, r *http.Request, allowed ...string) (v T, raw map[string]json.RawMessage, ok bool) {
	body, err := io.ReadAll(http.MaxBytesReader(w, r.Body, maxBody))
	if err == nil {
		err = json.Unmarshal(body, &raw)
	}
	if err != nil || raw == nil {
		invalid(w, "", "Request body must be a JSON object.")
		return
	}
	for k := range raw {
		if !slices.Contains(allowed, k) {
			invalid(w, k, "Unknown field "+k+".")
			return
		}
	}
	if err := json.Unmarshal(body, &v); err != nil {
		invalid(w, "", "A field has the wrong type: "+err.Error())
		return
	}
	return v, raw, true
}

// present reports whether key is in the body with a non-null value.
func present(raw map[string]json.RawMessage, key string) bool {
	v, ok := raw[key]
	return ok && string(v) != "null"
}

func setOf(raw map[string]json.RawMessage) map[string]bool {
	set := make(map[string]bool, len(raw))
	for k := range raw {
		set[k] = true
	}
	return set
}

// storeErr maps a store error to its HTTP response.
func storeErr(w http.ResponseWriter, err error) {
	var ve store.ErrValidation
	switch {
	case errors.As(err, &ve):
		invalid(w, ve.Field, ve.Msg)
	case errors.Is(err, store.ErrNotFound):
		writeError(w, http.StatusNotFound, "not_found", "Not found.", nil)
	case errors.Is(err, store.ErrDeleted):
		writeError(w, http.StatusGone, "deleted", "This item was deleted.", nil)
	case errors.Is(err, store.ErrAlreadyExists):
		writeError(w, http.StatusConflict, "already_exists", "An item with this id already exists.", nil)
	case errors.Is(err, store.ErrDuplicateBarcode):
		writeError(w, http.StatusConflict, "duplicate_barcode", "Another product already uses this barcode.", nil)
	case errors.Is(err, store.ErrAlreadyUndone):
		writeError(w, http.StatusConflict, "already_undone", "This bulk change was already undone.", nil)
	case errors.Is(err, store.ErrUndoExpired):
		writeError(w, http.StatusConflict, "undo_expired", "Bulk changes can only be undone within 24 hours.", nil)
	case errors.Is(err, store.ErrBadLink):
		invalid(w, "link_id", "That category or product no longer exists.")
	case errors.Is(err, store.ErrTooManyBanners):
		writeError(w, http.StatusConflict, "too_many_banners", "At most 10 posters can be on at once. Turn one off first.", nil)
	default:
		internalError(w, err)
	}
}
