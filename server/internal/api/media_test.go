package api

import (
	"bytes"
	"crypto/sha256"
	"encoding/hex"
	"errors"
	"fmt"
	"io"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"github.com/shaurya-8055/shopfront/server/internal/store"
)

func sha(b []byte) string { h := sha256.Sum256(b); return hex.EncodeToString(h[:]) }

func fixture(t *testing.T) []byte {
	t.Helper()
	b, err := os.ReadFile("testdata/1x1.webp")
	if err != nil {
		t.Fatal(err)
	}
	return b
}

func dirFiles(t *testing.T, dir string) []string {
	t.Helper()
	ents, err := os.ReadDir(dir)
	if err != nil {
		t.Fatal(err)
	}
	var names []string
	for _, e := range ents {
		names = append(names, e.Name())
	}
	return names
}

func TestMedia_OK(t *testing.T) {
	now := testNow
	srv, st, fv, dir := newTestServerMedia(t, &now)
	tok, _ := asOwner(t, srv, st, fv)
	img := fixture(t)
	path := "/api/v1/media/" + sha(img)

	code, b := do(t, srv, "PUT", path, tok, string(img))
	if code != 201 || b["sha"] != sha(img) || b["size"] != float64(len(img)) {
		t.Fatalf("%d %v", code, b)
	}
	got, err := os.ReadFile(filepath.Join(dir, sha(img)+".webp"))
	if err != nil || !bytes.Equal(got, img) {
		t.Fatalf("stored file: %v", err)
	}
	if code, _ := do(t, srv, "PUT", path, tok, string(img)); code != 200 {
		t.Fatalf("repeat = %d", code)
	}
}

func TestMedia_FileMode0644(t *testing.T) {
	now := testNow
	srv, st, fv, dir := newTestServerMedia(t, &now)
	tok, _ := asOwner(t, srv, st, fv)
	img := fixture(t)
	do(t, srv, "PUT", "/api/v1/media/"+sha(img), tok, string(img))
	fi, err := os.Stat(filepath.Join(dir, sha(img)+".webp"))
	if err != nil || fi.Mode().Perm() != 0o644 {
		t.Fatalf("%v %v", fi, err)
	}
}

func TestMedia_Rejections(t *testing.T) {
	now := testNow
	srv, st, fv, dir := newTestServerMedia(t, &now)
	tok, _ := asOwner(t, srv, st, fv)
	img := fixture(t)
	png := append([]byte("\x89PNG\r\n\x1a\n"), make([]byte, 32)...)
	big := append(append([]byte{}, img[:12]...), make([]byte, 2<<20-11)...) // 2 MB + 1 byte

	for _, c := range []struct {
		name, path string
		body       []byte
		status     int
		code       string
	}{
		{"hash mismatch", "/api/v1/media/" + strings.Repeat("0", 64), img, 422, "hash_mismatch"},
		{"not webp", "/api/v1/media/" + sha(png), png, 422, "validation"},
		{"too large", "/api/v1/media/" + sha(big), big, 413, "too_large"},
		{"bad sha in path", "/api/v1/media/" + strings.ToUpper(sha(img)), img, 422, "validation"},
		{"short sha", "/api/v1/media/abc", img, 422, "validation"},
	} {
		code, b := do(t, srv, "PUT", c.path, tok, string(c.body))
		if code != c.status || errCode(b) != c.code {
			t.Errorf("%s: %d %v", c.name, code, b)
		}
	}
	if names := dirFiles(t, dir); len(names) != 0 {
		t.Fatalf("MEDIA_DIR not empty: %v", names)
	}
}

// A body streamed without a Content-Length that exceeds the cap is cut by MaxBytesReader, not by the header check.
func TestMedia_TooLargeChunked(t *testing.T) {
	now := testNow
	srv, st, fv, dir := newTestServerMedia(t, &now)
	tok, _ := asOwner(t, srv, st, fv)
	img := fixture(t)
	body := io.MultiReader(bytes.NewReader(img[:12]), bytes.NewReader(make([]byte, 2<<20)))
	req, _ := http.NewRequest("PUT", srv.URL+"/api/v1/media/"+strings.Repeat("0", 64), body)
	req.Header.Set("Idempotency-Key", "k1")
	req.Header.Set("Authorization", "Bearer "+tok)
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()
	if resp.StatusCode != 413 {
		t.Fatalf("status %d", resp.StatusCode)
	}
	if names := dirFiles(t, dir); len(names) != 0 {
		t.Fatalf("MEDIA_DIR not empty: %v", names)
	}
}

// The connection dies mid-body: nothing may be left behind.
func TestMedia_NoTempLeftovers(t *testing.T) {
	now := testNow
	srv, st, fv, dir := newTestServerMedia(t, &now)
	tok, _ := asOwner(t, srv, st, fv)
	img := fixture(t)
	body := io.MultiReader(bytes.NewReader(img), errReader{})
	req, _ := http.NewRequest("PUT", srv.URL+"/api/v1/media/"+sha(img), body)
	req.Header.Set("Idempotency-Key", "k2")
	req.Header.Set("Authorization", "Bearer "+tok)
	if resp, err := http.DefaultClient.Do(req); err == nil {
		resp.Body.Close()
	}
	time.Sleep(300 * time.Millisecond) // let the handler notice the cut
	if names := dirFiles(t, dir); len(names) != 0 {
		t.Fatalf("MEDIA_DIR not empty: %v", names)
	}
}

type errReader struct{}

func (errReader) Read([]byte) (int, error) { return 0, errors.New("connection cut") }

func TestMedia_DeviceForbiddenAndNoAuth(t *testing.T) {
	srv, st, _ := newTestServer(t)
	img := fixture(t)
	path := "/api/v1/media/" + sha(img)
	if code, b := do(t, srv, "PUT", path, asDevice(t, st), string(img)); code != 403 || errCode(b) != "forbidden" {
		t.Fatalf("device: %d %v", code, b)
	}
	if code, b := do(t, srv, "PUT", path, "", string(img)); code != 401 {
		t.Fatalf("no token: %d %v", code, b)
	}
}

func TestAddPhoto_RequiresFiles(t *testing.T) {
	now := testNow
	srv, st, fv, _ := newTestServerMedia(t, &now)
	tok, _ := asOwner(t, srv, st, fv)
	prod := newProd(t, srv, tok, newCat(t, srv, tok), "")
	img := fixture(t)
	h := sha(img)
	pid := store.NewTestID()
	body := fmt.Sprintf(`{"id":%q,"position":0,"sha_thumb":%q,"sha_medium":%q,"sha_full":%q,"width":800,"height":600}`, pid, h, h, h)
	path := "/api/v1/products/" + prod + "/photos"

	code, b := do(t, srv, "POST", path, tok, body)
	e, _ := b["error"].(map[string]any)
	if code != 422 || errCode(b) != "validation" || e["field"] != "sha_thumb" || e["message"] != "upload media first" {
		t.Fatalf("%d %v", code, b)
	}
	if code, b := do(t, srv, "PUT", "/api/v1/media/"+h, tok, string(img)); code != 201 {
		t.Fatalf("%d %v", code, b)
	}
	code, b = do(t, srv, "POST", path, tok, body)
	if code != 201 || b["id"] != pid || b["product_id"] != prod || b["seq"] == nil {
		t.Fatalf("%d %v", code, b)
	}
	_, ch := changes(t, srv, tok, "")
	found := false
	for _, c := range ch["changes"].([]any) {
		if m := c.(map[string]any); m["kind"] == "photo" && m["data"].(map[string]any)["id"] == pid {
			found = true
		}
	}
	if !found {
		t.Fatalf("photo not in changes: %v", ch)
	}
	if code, b := do(t, srv, "POST", path, tok, body); code != 409 || errCode(b) != "already_exists" {
		t.Fatalf("same id twice: %d %v", code, b)
	}
}

func TestPhoto_PatchDeleteGone(t *testing.T) {
	now := testNow
	srv, st, fv, dir := newTestServerMedia(t, &now)
	tok, _ := asOwner(t, srv, st, fv)
	prod := newProd(t, srv, tok, newCat(t, srv, tok), "")
	img := fixture(t)
	h := sha(img)
	do(t, srv, "PUT", "/api/v1/media/"+h, tok, string(img))
	pid := store.NewTestID()
	body := fmt.Sprintf(`{"id":%q,"position":0,"sha_thumb":%q,"sha_medium":%q,"sha_full":%q,"width":800,"height":600}`, pid, h, h, h)
	if code, b := do(t, srv, "POST", "/api/v1/products/"+prod+"/photos", tok, body); code != 201 {
		t.Fatalf("%d %v", code, b)
	}
	path := "/api/v1/photos/" + pid
	if code, b := do(t, srv, "PATCH", path, tok, `{"position":3}`); code != 200 || b["position"] != 3.0 {
		t.Fatalf("%d %v", code, b)
	}
	if code, b := do(t, srv, "PATCH", path, tok, `{"position":4}`); code != 422 {
		t.Fatalf("%d %v", code, b)
	}
	if code, _ := do(t, srv, "DELETE", path, tok, ""); code != 204 {
		t.Fatalf("delete = %d", code)
	}
	if code, b := do(t, srv, "DELETE", path, tok, ""); code != 410 || errCode(b) != "deleted" {
		t.Fatalf("delete again: %d %v", code, b)
	}
	if code, b := do(t, srv, "PATCH", path, tok, `{"position":1}`); code != 410 {
		t.Fatalf("patch deleted: %d %v", code, b)
	}
	if code, _ := do(t, srv, "DELETE", "/api/v1/photos/"+store.NewTestID(), tok, ""); code != 404 {
		t.Fatalf("missing = %d", code)
	}
	if _, err := os.Stat(filepath.Join(dir, h+".webp")); err != nil {
		t.Fatalf("files must stay after tombstone: %v", err)
	}
	_, ch := changes(t, srv, tok, "")
	last := ch["changes"].([]any)
	if m := last[len(last)-1].(map[string]any); m["kind"] != "photo" || m["data"].(map[string]any)["deleted"] != true {
		t.Fatalf("tombstone not last in changes: %v", m)
	}
}

// A cut upload must not poison its Idempotency-Key: the retry with the same key has to go through.
func TestMedia_CutUploadRetriesWithSameKey(t *testing.T) {
	now := testNow
	srv, st, fv, dir := newTestServerMedia(t, &now)
	tok, _ := asOwner(t, srv, st, fv)
	img := fixture(t)
	path := srv.URL + "/api/v1/media/" + sha(img)
	// Declared length longer than what is sent, then the connection closes: the server sees an unexpected EOF.
	req, _ := http.NewRequest("PUT", path, io.MultiReader(bytes.NewReader(img[:20]), errReader{}))
	req.Header.Set("Idempotency-Key", "K")
	req.Header.Set("Authorization", "Bearer "+tok)
	if resp, err := http.DefaultClient.Do(req); err == nil {
		resp.Body.Close()
	}
	time.Sleep(300 * time.Millisecond)
	if code, b := doKey(t, srv, "PUT", "/api/v1/media/"+sha(img), tok, string(img), "K"); code != 201 {
		t.Fatalf("retry = %d %v", code, b)
	}
	if _, err := os.Stat(filepath.Join(dir, sha(img)+".webp")); err != nil {
		t.Fatal(err)
	}
}

func TestPhotoWrites_NoToken401(t *testing.T) {
	srv, _, _ := newTestServer(t)
	id := store.NewTestID()
	for _, c := range []struct{ method, path, body string }{
		{"POST", "/api/v1/products/" + id + "/photos", `{}`},
		{"PATCH", "/api/v1/photos/" + id, `{"position":1}`},
		{"DELETE", "/api/v1/photos/" + id, ""},
	} {
		if code, b := do(t, srv, c.method, c.path, "", c.body); code != 401 || errCode(b) != "unauthenticated" {
			t.Errorf("%s %s: %d %v", c.method, c.path, code, b)
		}
	}
}
