package main

import (
	"context"
	"flag"
	"fmt"
	"os"
	"time"

	"github.com/shaurya-8055/shopfront/server/internal/config"
	"github.com/shaurya-8055/shopfront/server/internal/store"
)

// publishAPK implements `shopfront publish-apk`; it returns the process exit code.
func publishAPK(args []string) int {
	fs := flag.NewFlagSet("publish-apk", flag.ContinueOnError)
	file := fs.String("file", "", "path to the signed APK (required)")
	code := fs.Int64("version-code", 0, "Android versionCode, greater than the latest release (required)")
	name := fs.String("version-name", "", "Android versionName (required)")
	min := fs.Int64("min-supported", 0, "oldest versionCode still allowed to run (required)")
	notes := fs.String("notes", "", "release notes")
	if err := fs.Parse(args); err != nil {
		return 2
	}
	if *file == "" || *code == 0 || *name == "" || *min == 0 {
		fmt.Fprintln(os.Stderr, "publish-apk: --file, --version-code, --version-name and --min-supported are required")
		fs.Usage()
		return 2
	}
	cfg, err := config.Load(os.Getenv)
	if err != nil {
		fmt.Fprintln(os.Stderr, err)
		return 1
	}
	st, err := store.Open(cfg.DBPath)
	if err != nil {
		fmt.Fprintln(os.Stderr, err)
		return 1
	}
	defer st.Close()
	r := store.Release{VersionCode: *code, VersionName: *name, MinSupported: *min}
	if *notes != "" {
		r.Notes = notes
	}
	r, err = st.PublishAPK(context.Background(), cfg.MediaDir, *file, r, time.Now())
	if err != nil {
		fmt.Fprintln(os.Stderr, err)
		return 1
	}
	fmt.Printf("published %s (version %d, sha256 %s)\n", r.FileName, r.VersionCode, r.SHA256)
	return 0
}
