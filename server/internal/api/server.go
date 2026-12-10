// Package api holds the HTTP handlers.
package api

import (
	"context"
	"encoding/json"
	"net/http"
)

// Deps are the handlers' dependencies; it grows as later tasks add features.
type Deps struct {
	Ping func(context.Context) error // database liveness check
}

func New(d Deps) http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /healthz", func(w http.ResponseWriter, r *http.Request) {
		db := d.Ping(r.Context()) == nil
		w.Header().Set("Content-Type", "application/json")
		if !db {
			w.WriteHeader(http.StatusServiceUnavailable)
		}
		json.NewEncoder(w).Encode(struct {
			OK bool `json:"ok"`
			DB bool `json:"db"`
		}{db, db})
	})
	return mux
}
