package api

import (
	"net/http"
	"os"

	"github.com/shaurya-8055/shopfront/server/internal/store"
)

type bannerBody struct {
	Sha      string  `json:"sha"`
	Title    *string `json:"title"`
	LinkKind *string `json:"link_kind"`
	LinkID   *string `json:"link_id"`
	Active   *bool   `json:"active"`
	Position *int    `json:"position"`
}

func (a *app) listBanners(w http.ResponseWriter, r *http.Request) {
	out, err := a.d.Store.ListBanners(r.Context())
	ok(w, out, err)
}

func (a *app) createBanner(w http.ResponseWriter, r *http.Request) {
	b, _, good := decodeBody[bannerBody](w, r, "sha", "title", "link_kind", "link_id")
	if !good {
		return
	}
	// The shape check comes first: it keeps the value safe to use in a file path.
	if !store.ShaRE.MatchString(b.Sha) {
		invalid(w, "sha", "The image hash must be 64 lowercase hex characters.")
		return
	}
	if _, err := os.Stat(mediaPath(a.d.Config.MediaDir, b.Sha)); err != nil {
		invalid(w, "sha", "upload media first")
		return
	}
	var title, kind string
	if b.Title != nil {
		title = *b.Title
	}
	if b.LinkKind != nil {
		kind = *b.LinkKind
	}
	out, err := a.d.Store.CreateBanner(r.Context(), actorFrom(r), b.Sha, title, kind, b.LinkID)
	created(w, out, err)
}

func (a *app) patchBanner(w http.ResponseWriter, r *http.Request) {
	b, _, good := decodeBody[bannerBody](w, r, "title", "link_kind", "link_id", "active", "position")
	if !good {
		return
	}
	out, err := a.d.Store.PatchBanner(r.Context(), actorFrom(r), r.PathValue("id"), store.BannerPatch{
		Title: b.Title, LinkKind: b.LinkKind, LinkID: b.LinkID, Active: b.Active, Position: b.Position,
	})
	ok(w, out, err)
}

func (a *app) deleteBanner(w http.ResponseWriter, r *http.Request) {
	if err := a.d.Store.DeleteBanner(r.Context(), actorFrom(r), r.PathValue("id")); err != nil {
		storeErr(w, err)
		return
	}
	w.WriteHeader(http.StatusNoContent)
}
