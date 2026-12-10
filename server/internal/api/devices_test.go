package api

import (
	"strings"
	"testing"
	"time"
)

func TestPairing_OneTime(t *testing.T) {
	now := testNow
	srv, _, fv := newTestServerAt(t, &now)
	admin := asAdmin(t, srv, fv)
	code, body := do(t, srv, "POST", "/api/v1/devices/pairing-codes", admin, `{"name":"Counter","pin":"123456"}`)
	if code != 201 {
		t.Fatalf("create = %d %v", code, body)
	}
	pc := body["code"].(string)
	if want := `{"v":1,"server":"https://shop.example.com","code":"` + pc + `"}`; body["qr_payload"] != want {
		t.Errorf("qr_payload = %v", body["qr_payload"])
	}
	if body["expires_at"] == "" {
		t.Error("no expires_at")
	}
	code, dev := do(t, srv, "POST", "/api/v1/devices/redeem", "", `{"code":"`+pc+`"}`)
	if code != 201 || dev["name"] != "Counter" || !strings.HasPrefix(dev["device_token"].(string), "d_") || !strings.HasPrefix(dev["pin_hash"].(string), "pbkdf2-sha256$") {
		t.Fatalf("redeem = %d %v", code, dev)
	}
	if c, _ := do(t, srv, "GET", "/api/v1/changes", dev["device_token"].(string), ""); c != 200 {
		t.Errorf("new device token = %d", c)
	}
	code, again := do(t, srv, "POST", "/api/v1/devices/redeem", "", `{"code":"`+pc+`"}`)
	if code != 404 || errCode(again) != "not_found" {
		t.Errorf("second redeem = %d %v", code, again)
	}
	if code, m := do(t, srv, "POST", "/api/v1/devices/redeem", "", `{"code":"nope"}`); code != 404 || errCode(m) != "not_found" {
		t.Errorf("unknown code = %d %v", code, m)
	}
}

func TestPairing_Expired(t *testing.T) {
	now := testNow
	srv, _, fv := newTestServerAt(t, &now)
	admin := asAdmin(t, srv, fv)
	_, body := do(t, srv, "POST", "/api/v1/devices/pairing-codes", admin, `{"name":"Counter","pin":"123456"}`)
	now = now.Add(11 * time.Minute)
	if code, m := do(t, srv, "POST", "/api/v1/devices/redeem", "", `{"code":"`+body["code"].(string)+`"}`); code != 404 || errCode(m) != "not_found" {
		t.Errorf("expired redeem = %d %v", code, m)
	}
}

func TestPairing_Validation(t *testing.T) {
	srv, st, fv := newTestServer(t)
	admin := asAdmin(t, srv, fv)
	for _, b := range []string{`{"name":"A","pin":"12345"}`, `{"name":"A","pin":"12345a"}`, `{"name":"A","pin":"١٢٣٤٥٦"}`, `{"name":" ","pin":"123456"}`, `{"name":"` + strings.Repeat("x", 61) + `","pin":"123456"}`} {
		if code, m := do(t, srv, "POST", "/api/v1/devices/pairing-codes", admin, b); code != 422 || errCode(m) != "validation" {
			t.Errorf("%s = %d %v", b, code, m)
		}
	}
	owner, _ := asOwner(t, srv, st, fv)
	if code, _ := do(t, srv, "POST", "/api/v1/devices/pairing-codes", owner, `{"name":"A","pin":"123456"}`); code != 403 {
		t.Errorf("owner = %d", code)
	}
}

func TestDevices_AuthAndNoLeak(t *testing.T) {
	srv, st, fv := newTestServer(t)
	for _, r := range [][2]string{{"POST", "/api/v1/devices/pairing-codes"}, {"GET", "/api/v1/devices"}, {"DELETE", "/api/v1/devices/x"}, {"GET", "/api/v1/stats/top-products"}, {"POST", "/api/v1/taps"}} {
		if code, _ := do(t, srv, r[0], r[1], "", `{}`); code != 401 {
			t.Errorf("%v without token = %d", r, code)
		}
	}
	admin := asAdmin(t, srv, fv)
	asDevice(t, st)
	raw, _ := doRaw(t, srv, "GET", "/api/v1/devices", admin)
	if strings.Contains(raw, "hash") || !strings.Contains(raw, "Counter tablet") {
		t.Errorf("devices body = %s", raw)
	}
}

func TestRevokedDevice401(t *testing.T) {
	srv, _, fv := newTestServer(t)
	admin := asAdmin(t, srv, fv)
	_, body := do(t, srv, "POST", "/api/v1/devices/pairing-codes", admin, `{"name":"Counter","pin":"123456"}`)
	_, dev := do(t, srv, "POST", "/api/v1/devices/redeem", "", `{"code":"`+body["code"].(string)+`"}`)
	tok := dev["device_token"].(string)
	id := dev["device_id"].(string)
	if code, _ := do(t, srv, "DELETE", "/api/v1/devices/"+id, admin, ""); code != 204 {
		t.Fatalf("revoke = %d", code)
	}
	if code, _ := do(t, srv, "DELETE", "/api/v1/devices/"+id, admin, ""); code != 204 {
		t.Errorf("re-revoke = %d", code)
	}
	if code, _ := do(t, srv, "DELETE", "/api/v1/devices/nope", admin, ""); code != 404 {
		t.Errorf("missing = %d", code)
	}
	if code, _ := do(t, srv, "GET", "/api/v1/changes", tok, ""); code != 401 {
		t.Errorf("revoked token = %d", code)
	}
}
