package api

import (
	"net/http"
	"strconv"

	"github.com/shaurya-8055/shopfront/server/internal/store"
)

func (a *app) postTaps(w http.ResponseWriter, r *http.Request) {
	in, _, good := decodeBody[struct {
		Counts []store.TapCount `json:"counts"`
	}](w, r, "counts")
	if !good {
		return
	}
	if err := a.d.Store.AddTaps(r.Context(), in.Counts); err != nil {
		storeErr(w, err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]int{"accepted": len(in.Counts)})
}

func (a *app) topProducts(w http.ResponseWriter, r *http.Request) {
	days := 7
	if q := r.URL.Query().Get("days"); q != "" {
		var err error
		if days, err = strconv.Atoi(q); err != nil || days < 1 || days > 365 {
			invalid(w, "days", "days must be between 1 and 365.")
			return
		}
	}
	today := a.d.Now().In(a.d.Config.ShopTZ)
	const layout = "2006-01-02"
	res, err := a.d.Store.TopProducts(r.Context(), today.AddDate(0, 0, 1-days).Format(layout), today.Format(layout))
	ok(w, res, err)
}
