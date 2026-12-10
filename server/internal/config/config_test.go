package config

import (
	"reflect"
	"strings"
	"testing"
)

var full = map[string]string{
	"DB_PATH":           "/data/shop.db",
	"MEDIA_DIR":         "/data/media",
	"ADMIN_EMAIL":       "owner@example.com",
	"GOOGLE_CLIENT_IDS": "a, b",
	"PORT":              "8080",
	"PUBLIC_BASE_URL":   "https://shop.example.com",
}

func env(m map[string]string) func(string) string {
	return func(k string) string { return m[k] }
}

func TestLoad_MissingRequired(t *testing.T) {
	for name := range full {
		m := map[string]string{}
		for k, v := range full {
			m[k] = v
		}
		m[name] = ""
		_, err := Load(env(m))
		if err == nil || !strings.Contains(err.Error(), name) {
			t.Errorf("%s empty: got err %v, want error naming it", name, err)
		}
	}
}

func TestLoad_OK(t *testing.T) {
	c, err := Load(env(full))
	if err != nil {
		t.Fatal(err)
	}
	if want := []string{"a", "b"}; !reflect.DeepEqual(c.GoogleClientIDs, want) {
		t.Errorf("GoogleClientIDs = %v, want %v", c.GoogleClientIDs, want)
	}
	if c.ShopTZ.String() != "Asia/Kolkata" {
		t.Errorf("ShopTZ = %v, want Asia/Kolkata", c.ShopTZ)
	}
	if c.DBPath != "/data/shop.db" || c.Port != "8080" {
		t.Errorf("unexpected config %+v", c)
	}
}

func TestLoad_TrimsTrailingSlashOnBaseURL(t *testing.T) {
	m := map[string]string{}
	for k, v := range full {
		m[k] = v
	}
	m["PUBLIC_BASE_URL"] = "https://shop.example.com//"
	c, err := Load(env(m))
	if err != nil || c.PublicBaseURL != "https://shop.example.com" {
		t.Fatalf("got %q, %v", c.PublicBaseURL, err)
	}
}
