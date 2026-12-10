package api

import (
	"net/http"

	"github.com/shaurya-8055/shopfront/server/internal/store"
)

func bulkRequest(w http.ResponseWriter, r *http.Request) (req store.BulkRequest, ok bool) {
	body, raw, good := decodeBody[struct {
		CategoryID string `json:"category_id"`
		Mode       string `json:"mode"`
		Amount     int64  `json:"amount"`
		RoundTo    int64  `json:"round_to"`
	}](w, r, "category_id", "mode", "amount", "round_to")
	if !good {
		return
	}
	for _, k := range []string{"category_id", "mode", "amount", "round_to"} {
		if !present(raw, k) {
			invalid(w, k, k+" is required.")
			return
		}
	}
	return store.BulkRequest{CategoryID: body.CategoryID, Mode: body.Mode, Amount: body.Amount, RoundTo: body.RoundTo}, true
}

func (a *app) bulkPreview(w http.ResponseWriter, r *http.Request) {
	if req, good := bulkRequest(w, r); good {
		lines, err := a.d.Store.BulkPreview(r.Context(), req)
		ok(w, lines, err)
	}
}

func (a *app) bulkApply(w http.ResponseWriter, r *http.Request) {
	req, good := bulkRequest(w, r)
	if !good {
		return
	}
	id, changed, err := a.d.Store.BulkApply(r.Context(), actorFrom(r), req)
	if err != nil {
		storeErr(w, err)
		return
	}
	writeJSON(w, http.StatusCreated, map[string]any{"bulk_id": id, "changed": changed})
}

func (a *app) bulkUndo(w http.ResponseWriter, r *http.Request) {
	res, err := a.d.Store.BulkUndo(r.Context(), actorFrom(r), r.PathValue("id"), a.d.Now())
	ok(w, res, err)
}

func (a *app) bulkUndoPreview(w http.ResponseWriter, r *http.Request) {
	res, err := a.d.Store.BulkUndoPreview(r.Context(), r.PathValue("id"), a.d.Now())
	ok(w, res, err)
}
