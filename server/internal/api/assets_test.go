package api

import (
	"encoding/json"
	"regexp"
	"strings"
	"testing"
)

func TestAssets_ServedImmutable(t *testing.T) {
	srv, _ := newPublicServer(t, nil)
	for name, ct := range map[string]string{"jakarta.woff2": "font/woff2", "pencil.webp": "image/webp"} {
		code, h, body := pubGet(t, srv, assetURL(name))
		if code != 200 || h.Get("Content-Type") != ct || h.Get("Cache-Control") != "public, max-age=31536000, immutable" || len(body) == 0 {
			t.Fatalf("%s: %d %v", name, code, h)
		}
	}
}

func TestAssets_UnknownIs404JSON(t *testing.T) {
	srv, _ := newPublicServer(t, nil)
	for _, p := range []string{"/assets/nope.js", "/assets/cart.test.mjs", "/assets/", "/assets/..%2fpublic.go"} {
		code, h, body := pubGet(t, srv, p)
		var e struct{ Error struct{ Code string } }
		if code != 404 || !strings.HasPrefix(h.Get("Content-Type"), "application/json") ||
			json.Unmarshal([]byte(body), &e) != nil || e.Error.Code != "not_found" {
			t.Fatalf("%s: %d %v %s", p, code, h, body)
		}
	}
}

func TestAssets_URLVersioned(t *testing.T) {
	if !regexp.MustCompile(`^/assets/jakarta\.woff2\?v=[0-9a-f]{8}$`).MatchString(assetURL("jakarta.woff2")) {
		t.Fatal(assetURL("jakarta.woff2"))
	}
	a, b, a2, b2 := []byte("a"), []byte("b"), []byte("a2"), []byte("b2")
	if assetVersion(a, b) == assetVersion(a, b2) || assetVersion(a, b) == assetVersion(a2, b) {
		t.Fatal("version ignores a part")
	}
	if assetURL("nope.js") != "/assets/nope.js" {
		t.Fatal(assetURL("nope.js"))
	}
}

func TestAssets_Budgets(t *testing.T) {
	ents, _ := webFS.ReadDir("web")
	for _, e := range ents {
		b, _ := webFS.ReadFile("web/" + e.Name())
		switch {
		case e.Name() == "jakarta.woff2" && len(b) > 60*1024, strings.HasSuffix(e.Name(), ".webp") && len(b) > 12*1024:
			t.Errorf("%s is %d bytes", e.Name(), len(b))
		}
	}
	app, err1 := webFS.ReadFile("web/app.mjs")
	cart, err2 := webFS.ReadFile("web/cart.mjs")
	if err1 != nil || err2 != nil {
		t.Skip("scripts not present yet")
	}
	// 16 KiB since the carousel pause button and "+ Add" pill (was 15 KiB, 46 bytes to spare)
	if len(app)+len(cart) > 16*1024 {
		t.Errorf("scripts are %d bytes", len(app)+len(cart))
	}
}
