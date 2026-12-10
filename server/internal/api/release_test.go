package api

import (
	"archive/zip"
	"context"
	"crypto/sha256"
	"encoding/hex"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"github.com/shaurya-8055/shopfront/server/internal/config"
	"github.com/shaurya-8055/shopfront/server/internal/store"
)

// fakeAPK writes a tiny zip (an APK is a zip) and returns its path and SHA-256.
func fakeAPK(t *testing.T, content string) (string, string) {
	t.Helper()
	p := filepath.Join(t.TempDir(), "in.apk")
	f, err := os.Create(p)
	if err != nil {
		t.Fatal(err)
	}
	zw := zip.NewWriter(f)
	w, _ := zw.Create("AndroidManifest.xml")
	io.WriteString(w, content)
	if err := zw.Close(); err != nil {
		t.Fatal(err)
	}
	f.Close()
	b, _ := os.ReadFile(p)
	sum := sha256.Sum256(b)
	return p, hex.EncodeToString(sum[:])
}

func publish(t *testing.T, st *store.Store, dir string, code, min int64) (store.Release, error) {
	t.Helper()
	src, _ := fakeAPK(t, "v"+string(rune('0'+code)))
	return st.PublishAPK(context.Background(), dir, src, store.Release{VersionCode: code, VersionName: "1.0", MinSupported: min}, testNow)
}

func getRaw(t *testing.T, url string) (int, string, string) {
	t.Helper()
	resp, err := http.Get(url)
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	b, _ := io.ReadAll(resp.Body)
	return resp.StatusCode, string(b), resp.Header.Get("Content-Type")
}

func TestLatest_None404(t *testing.T) {
	srv, _, _ := newTestServer(t)
	code, body := do(t, srv, "GET", "/api/v1/app/latest", "", "")
	if code != 404 || errCode(body) != "not_found" {
		t.Fatalf("got %d %v", code, body)
	}
}

func TestPublishThenLatest(t *testing.T) {
	srv, st, _, dir := newTestServerMedia(t, &[]time.Time{testNow}[0])
	src, sum := fakeAPK(t, "hello")
	notes := "first"
	if _, err := st.PublishAPK(context.Background(), dir, src, store.Release{VersionCode: 3, VersionName: "1.2", MinSupported: 2, Notes: &notes}, testNow); err != nil {
		t.Fatal(err)
	}
	code, body := do(t, srv, "GET", "/api/v1/app/latest", "", "")
	if code != 200 || body["sha256"] != sum || body["version_code"] != float64(3) || body["version_name"] != "1.2" ||
		body["min_supported_version_code"] != float64(2) || body["notes"] != "first" ||
		body["url"] != "https://shop.example.com/media/app/shopfront-3.apk" {
		t.Fatalf("got %d %v", code, body)
	}
	b, err := os.ReadFile(filepath.Join(dir, "app", "shopfront-3.apk"))
	if err != nil {
		t.Fatal(err)
	}
	if h := sha256.Sum256(b); hex.EncodeToString(h[:]) != sum {
		t.Fatal("stored file differs from source")
	}
	if fi, _ := os.Stat(filepath.Join(dir, "app", "shopfront-3.apk")); fi.Mode().Perm() != 0o644 {
		t.Fatalf("mode = %v", fi.Mode().Perm())
	}
}

func TestPublish_NullNotes(t *testing.T) {
	srv, st, _, dir := newTestServerMedia(t, &[]time.Time{testNow}[0])
	if _, err := publish(t, st, dir, 1, 1); err != nil {
		t.Fatal(err)
	}
	if _, body := do(t, srv, "GET", "/api/v1/app/latest", "", ""); body["notes"] != nil {
		t.Fatalf("notes = %v", body["notes"])
	}
}

func TestPublish_RejectsOlder(t *testing.T) {
	_, st, _, dir := newTestServerMedia(t, &[]time.Time{testNow}[0])
	if _, err := publish(t, st, dir, 5, 1); err != nil {
		t.Fatal(err)
	}
	for _, c := range []int64{5, 4} {
		if _, err := publish(t, st, dir, c, 1); err == nil {
			t.Fatalf("version %d accepted after 5", c)
		}
	}
	ents, _ := os.ReadDir(filepath.Join(dir, "app"))
	if len(ents) != 1 {
		t.Fatalf("app dir has %d entries, want 1", len(ents))
	}
}

func TestPublish_RejectsBadInput(t *testing.T) {
	_, st, _, dir := newTestServerMedia(t, &[]time.Time{testNow}[0])
	notZip := filepath.Join(t.TempDir(), "x.apk")
	os.WriteFile(notZip, []byte("not a zip at all"), 0o644)
	zipSrc, _ := fakeAPK(t, "x")
	ctx := context.Background()
	for name, c := range map[string]struct {
		src string
		r   store.Release
	}{
		"not a zip":      {notZip, store.Release{VersionCode: 1, VersionName: "1", MinSupported: 1}},
		"min > code":     {zipSrc, store.Release{VersionCode: 1, VersionName: "1", MinSupported: 2}},
		"min < 1":        {zipSrc, store.Release{VersionCode: 1, VersionName: "1", MinSupported: 0}},
		"empty name":     {zipSrc, store.Release{VersionCode: 1, VersionName: "", MinSupported: 1}},
		"missing source": {filepath.Join(t.TempDir(), "nope"), store.Release{VersionCode: 1, VersionName: "1", MinSupported: 1}},
	} {
		if _, err := st.PublishAPK(ctx, dir, c.src, c.r, testNow); err == nil {
			t.Errorf("%s: accepted", name)
		}
	}
	if ents, _ := os.ReadDir(filepath.Join(dir, "app")); len(ents) != 0 {
		t.Fatalf("files left behind: %v", ents)
	}
	if _, err := st.LatestRelease(ctx); err != store.ErrNotFound {
		t.Fatalf("a release row was inserted: %v", err)
	}
}

func TestLatest_NoDoubleSlash(t *testing.T) {
	st := store.OpenTest(t)
	dir := t.TempDir()
	if _, err := publish(t, st, dir, 1, 1); err != nil {
		t.Fatal(err)
	}
	h := New(Deps{Store: st, Now: func() time.Time { return testNow },
		Config: config.Config{MediaDir: dir, PublicBaseURL: "https://shop.example.com/", ShopTZ: istZone(t)}})
	srv := httptest.NewServer(h)
	t.Cleanup(srv.Close)
	_, body := do(t, srv, "GET", "/api/v1/app/latest", "", "")
	if body["url"] != "https://shop.example.com/media/app/shopfront-1.apk" {
		t.Fatalf("url = %v", body["url"])
	}
}

func TestAppPage_ContainsLatestURL(t *testing.T) {
	srv, st, _, dir := newTestServerMedia(t, &[]time.Time{testNow}[0])
	src, _ := fakeAPK(t, "x")
	if _, err := st.PublishAPK(context.Background(), dir, src, store.Release{VersionCode: 2, VersionName: "<b>2.0</b>", MinSupported: 1}, testNow); err != nil {
		t.Fatal(err)
	}
	code, body, ct := getRaw(t, srv.URL+"/app")
	if code != 200 || !strings.HasPrefix(ct, "text/html; charset=utf-8") {
		t.Fatalf("got %d %q", code, ct)
	}
	for _, want := range []string{`href="https://shop.example.com/media/app/shopfront-2.apk"`, "ऐप डाउनलोड करें", "Download app", "&lt;b&gt;2.0&lt;/b&gt;"} {
		if !strings.Contains(body, want) {
			t.Errorf("page missing %q", want)
		}
	}
	if strings.Contains(body, "<b>2.0</b>") {
		t.Error("version name not escaped")
	}
}

func TestAppPage_NoRelease(t *testing.T) {
	srv, _, _ := newTestServer(t)
	code, body, _ := getRaw(t, srv.URL+"/app")
	if code != 200 || !strings.Contains(body, "No app published yet") || strings.Contains(body, "<a ") {
		t.Fatalf("got %d %s", code, body)
	}
}
