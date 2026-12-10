package api

import (
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"github.com/shaurya-8055/shopfront/server/internal/store"
)

func TestHealthz(t *testing.T) {
	h := New(Deps{Store: store.OpenTest(t)})
	rec := httptest.NewRecorder()
	h.ServeHTTP(rec, httptest.NewRequest("GET", "/healthz", nil))
	if rec.Code != http.StatusOK {
		t.Fatalf("status = %d", rec.Code)
	}
	if got := strings.TrimSpace(rec.Body.String()); got != `{"ok":true,"db":true}` {
		t.Errorf("body = %s", got)
	}
}
