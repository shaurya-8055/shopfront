// Package config loads the server's settings from environment variables.
package config

import (
	"fmt"
	"strings"
	"time"
	_ "time/tzdata" // embed tz database so SHOP_TZ works on minimal hosts
)

type Config struct {
	DBPath          string
	MediaDir        string
	AdminEmail      string
	GoogleClientIDs []string
	Port            string
	PublicBaseURL   string
	ShopTZ          *time.Location
	ShopName        string
	ShopWhatsApp    string // digits only, for wa.me links
	ShopMapsURL     string
}

// Load reads and validates configuration. It fails if any required variable is empty.
func Load(getenv func(string) string) (Config, error) {
	req := func(name string) string { return strings.TrimSpace(getenv(name)) }
	var c Config
	for _, f := range []struct {
		name string
		dst  *string
	}{
		{"DB_PATH", &c.DBPath},
		{"MEDIA_DIR", &c.MediaDir},
		{"ADMIN_EMAIL", &c.AdminEmail},
		{"PORT", &c.Port},
		{"PUBLIC_BASE_URL", &c.PublicBaseURL},
	} {
		if *f.dst = req(f.name); *f.dst == "" {
			return Config{}, fmt.Errorf("%s is required", f.name)
		}
	}
	c.PublicBaseURL = strings.TrimRight(c.PublicBaseURL, "/")
	for _, id := range strings.Split(req("GOOGLE_CLIENT_IDS"), ",") {
		if id = strings.TrimSpace(id); id != "" {
			c.GoogleClientIDs = append(c.GoogleClientIDs, id)
		}
	}
	if len(c.GoogleClientIDs) == 0 {
		return Config{}, fmt.Errorf("GOOGLE_CLIENT_IDS is required")
	}
	tz := req("SHOP_TZ")
	if tz == "" {
		tz = "Asia/Kolkata"
	}
	loc, err := time.LoadLocation(tz)
	if err != nil {
		return Config{}, fmt.Errorf("SHOP_TZ: %w", err)
	}
	c.ShopTZ = loc
	if c.ShopName = req("SHOP_NAME"); c.ShopName == "" {
		c.ShopName = "Pooja Book Dipo"
	}
	c.ShopWhatsApp = req("SHOP_WHATSAPP")
	for _, r := range c.ShopWhatsApp {
		if r < '0' || r > '9' {
			return Config{}, fmt.Errorf("SHOP_WHATSAPP must be digits only (country code included, no + or spaces)")
		}
	}
	c.ShopMapsURL = req("SHOP_MAPS_URL")
	return c, nil
}
