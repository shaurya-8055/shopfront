package api

import (
	"github.com/shaurya-8055/shopfront/server/internal/config"
	"github.com/shaurya-8055/shopfront/server/internal/store"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

const immutableCC = "public, max-age=31536000, immutable"

func mediaReq(t *testing.T, method, url string, hdr map[string]string) (*http.Response, string) {
	t.Helper()
	req, _ := http.NewRequest(method, url, nil)
	for k, v := range hdr {
		req.Header.Set(k, v)
	}
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	b, _ := io.ReadAll(resp.Body)
	return resp, string(b)
}

func TestGetMedia(t *testing.T) {
	now := testNow
	srv, _, _, dir := newTestServerMedia(t, &now)
	sha := strings.Repeat("ab", 32)
	body := "RIFFxxxxWEBPhello-world"
	os.WriteFile(filepath.Join(dir, sha+".webp"), []byte(body), 0o644)
	os.MkdirAll(filepath.Join(dir, "app"), 0o755)
	os.WriteFile(filepath.Join(dir, "app", "shopfront-7.apk"), []byte("APKDATA"), 0o644)
	outside := filepath.Join(t.TempDir(), "secret.webp")
	os.WriteFile(outside, []byte("TOPSECRET"), 0o644)
	link := strings.Repeat("cd", 32)
	if err := os.Symlink(outside, filepath.Join(dir, link+".webp")); err != nil {
		t.Fatal(err)
	}

	t.Run("serves webp", func(t *testing.T) {
		r, b := mediaReq(t, "GET", srv.URL+"/media/"+sha+".webp", nil)
		if r.StatusCode != 200 || b != body || r.Header.Get("Content-Type") != "image/webp" || r.Header.Get("Cache-Control") != immutableCC {
			t.Fatalf("got %d %q %q %q", r.StatusCode, b, r.Header.Get("Content-Type"), r.Header.Get("Cache-Control"))
		}
	})
	t.Run("head", func(t *testing.T) {
		if r, _ := mediaReq(t, "HEAD", srv.URL+"/media/"+sha+".webp", nil); r.StatusCode != 200 {
			t.Fatal(r.StatusCode)
		}
	})
	t.Run("range", func(t *testing.T) {
		r, b := mediaReq(t, "GET", srv.URL+"/media/"+sha+".webp", map[string]string{"Range": "bytes=0-3"})
		if r.StatusCode != 206 || b != "RIFF" {
			t.Fatalf("%d %q", r.StatusCode, b)
		}
	})
	t.Run("apk", func(t *testing.T) {
		r, b := mediaReq(t, "GET", srv.URL+"/media/app/shopfront-7.apk", nil)
		if r.StatusCode != 200 || b != "APKDATA" || r.Header.Get("Content-Type") != "application/vnd.android.package-archive" {
			t.Fatalf("%d %q %q", r.StatusCode, b, r.Header.Get("Content-Type"))
		}
	})
	notFound := map[string]string{
		"missing":      "/media/" + strings.Repeat("ef", 32) + ".webp",
		"symlink":      "/media/" + link + ".webp",
		"dir":          "/media/app/",
		"dotdot":       "/media/../x",
		"encoded":      "/media/%2e%2e/x",
		"uppercase":    "/media/" + strings.ToUpper(sha) + ".webp",
		"other ext":    "/media/" + sha + ".png",
		"bad apk name": "/media/app/evil.apk",
	}
	for name, p := range notFound {
		t.Run("404 "+name, func(t *testing.T) {
			r, b := mediaReq(t, "GET", srv.URL+p, nil)
			if r.StatusCode != 404 || r.Header.Get("Cache-Control") == immutableCC || strings.Contains(b, "TOPSECRET") || !strings.Contains(b, `"not_found"`) {
				t.Fatalf("%d %q cc=%q", r.StatusCode, b, r.Header.Get("Cache-Control"))
			}
		})
	}
}

func TestGetMedia_DirectoryWithServedName(t *testing.T) {
	now := testNow
	srv, _, _, dir := newTestServerMedia(t, &now)
	sha := strings.Repeat("12", 32)
	os.Mkdir(filepath.Join(dir, sha+".webp"), 0o755)
	if r, _ := mediaReq(t, "GET", srv.URL+"/media/"+sha+".webp", nil); r.StatusCode != 404 {
		t.Fatalf("dir = %d, want 404", r.StatusCode)
	}
}

// A big APK on a slow link outlasts the server's WriteTimeout; getMedia must extend the write deadline.
func TestGetMedia_SlowAPKDownloadSurvivesWriteTimeout(t *testing.T) {
	old := mediaWriteWindow
	mediaWriteWindow = 20 * time.Second
	t.Cleanup(func() { mediaWriteWindow = old })
	dir := t.TempDir()
	os.MkdirAll(filepath.Join(dir, "app"), 0o755)
	const size = 32 << 20
	os.WriteFile(filepath.Join(dir, "app", "shopfront-9.apk"), make([]byte, size), 0o644)
	h := New(Deps{Store: store.OpenTest(t), Verifier: &fakeVerifier{}, Now: func() time.Time { return testNow },
		Config: config.Config{AdminEmail: testAdminEmail, MediaDir: dir, ShopTZ: istZone(t)}})
	srv := httptest.NewUnstartedServer(h)
	srv.Config.WriteTimeout = 300 * time.Millisecond
	srv.Start()
	t.Cleanup(srv.Close)

	resp, err := http.Get(srv.URL + "/media/app/shopfront-9.apk")
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	buf, got := make([]byte, 1<<20), 0
	for {
		time.Sleep(60 * time.Millisecond)
		n, err := resp.Body.Read(buf)
		got += n
		if err != nil {
			break
		}
	}
	if got != size {
		t.Fatalf("received %d of %d bytes", got, size)
	}
}
