package api

import (
	"errors"
	"fmt"
	"net/http"
	"time"

	"github.com/shaurya-8055/shopfront/server/internal/store"
)

func (a *app) setPrice(w http.ResponseWriter, r *http.Request) {
	body, raw, good := decodeBody[struct {
		Price *int64 `json:"price_paise"`
		Base  *int64 `json:"base_price_paise"`
	}](w, r, "price_paise", "base_price_paise")
	if !good {
		return
	}
	for _, k := range []string{"price_paise", "base_price_paise"} {
		if !present(raw, k) {
			invalid(w, k, k+" is required.")
			return
		}
	}
	out, err := a.d.Store.SetPrice(r.Context(), actorFrom(r), r.PathValue("id"), *body.Price, *body.Base)
	var pc *store.PriceConflict
	if errors.As(err, &pc) {
		msg := fmt.Sprintf("Price was changed to ₹%d.%02d by %s.", pc.CurrentPaise/100, pc.CurrentPaise%100, pc.ChangedBy)
		writeError(w, http.StatusConflict, "price_conflict", msg, map[string]any{
			"current_price_paise": pc.CurrentPaise, "changed_by": pc.ChangedBy, "changed_at": pc.ChangedAt.UTC().Format(time.RFC3339Nano),
		})
		return
	}
	ok(w, out, err)
}

func (a *app) priceHistory(w http.ResponseWriter, r *http.Request) {
	out, err := a.d.Store.PriceHistory(r.Context(), r.PathValue("id"))
	ok(w, out, err)
}
