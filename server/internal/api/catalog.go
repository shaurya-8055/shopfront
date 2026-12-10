package api

import (
	"net/http"
	"strconv"

	"github.com/shaurya-8055/shopfront/server/internal/store"
)

var (
	categoryKeys = []string{"name_en", "name_hi", "sort_order", "display_style", "is_hidden"}
	productKeys  = []string{"category_id", "name_en", "name_hi", "search_aliases", "unit", "pack_size", "mrp_paise", "barcode", "stock_qty", "is_featured", "is_hidden"}
)

func created[T any](w http.ResponseWriter, v T, err error) {
	if err != nil {
		storeErr(w, err)
		return
	}
	writeJSON(w, http.StatusCreated, v)
}

func ok[T any](w http.ResponseWriter, v T, err error) {
	if err != nil {
		storeErr(w, err)
		return
	}
	writeJSON(w, http.StatusOK, v)
}

func (a *app) createCategory(w http.ResponseWriter, r *http.Request) {
	c, _, good := decodeBody[store.Category](w, r, append([]string{"id"}, categoryKeys...)...)
	if !good {
		return
	}
	out, err := a.d.Store.CreateCategory(r.Context(), actorFrom(r), c)
	created(w, out, err)
}

func (a *app) patchCategory(w http.ResponseWriter, r *http.Request) {
	p, raw, good := decodeBody[store.CategoryPatch](w, r, categoryKeys...)
	if !good {
		return
	}
	p.Set = setOf(raw)
	out, err := a.d.Store.PatchCategory(r.Context(), actorFrom(r), r.PathValue("id"), p)
	ok(w, out, err)
}

func (a *app) createProduct(w http.ResponseWriter, r *http.Request) {
	p, raw, good := decodeBody[store.Product](w, r, append([]string{"id", "price_paise"}, productKeys...)...)
	if !good {
		return
	}
	if !present(raw, "price_paise") {
		invalid(w, "price_paise", "price_paise is required.")
		return
	}
	if _, set := raw["unit"]; !set {
		p.Unit = "PIECE"
	}
	out, err := a.d.Store.CreateProduct(r.Context(), actorFrom(r), p)
	created(w, out, err)
}

func (a *app) getProduct(w http.ResponseWriter, r *http.Request) {
	out, err := a.d.Store.GetProduct(r.Context(), r.PathValue("id"))
	ok(w, out, err)
}

func (a *app) patchProduct(w http.ResponseWriter, r *http.Request) {
	p, raw, good := decodeBody[store.ProductPatch](w, r, append([]string{"price_paise"}, productKeys...)...)
	if !good {
		return
	}
	if _, set := raw["price_paise"]; set {
		invalid(w, "price_paise", "use PUT /price")
		return
	}
	p.Set = setOf(raw)
	out, err := a.d.Store.PatchProduct(r.Context(), actorFrom(r), r.PathValue("id"), p)
	ok(w, out, err)
}

func (a *app) deleteProduct(w http.ResponseWriter, r *http.Request) {
	if err := a.d.Store.DeleteProduct(r.Context(), actorFrom(r), r.PathValue("id")); err != nil {
		storeErr(w, err)
		return
	}
	w.WriteHeader(http.StatusNoContent)
}

func (a *app) changes(w http.ResponseWriter, r *http.Request) {
	q := r.URL.Query()
	since, limit := int64(0), 500
	if v := q.Get("since"); v != "" {
		n, err := strconv.ParseInt(v, 10, 64)
		if err != nil || n < 0 {
			invalid(w, "since", "since must be a whole number, 0 or more.")
			return
		}
		since = n
	}
	if v := q.Get("limit"); v != "" {
		n, err := strconv.Atoi(v)
		if err != nil || n < 1 {
			invalid(w, "limit", "limit must be a whole number, 1 or more.")
			return
		}
		limit = min(n, 1000)
	}
	page, err := a.d.Store.Changes(r.Context(), since, limit)
	ok(w, page, err)
}
