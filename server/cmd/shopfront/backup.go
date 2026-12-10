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

const keepBackups = 14

// backupDB implements `shopfront backup`; it returns the process exit code.
func backupDB(args []string) int {
	fs := flag.NewFlagSet("backup", flag.ContinueOnError)
	out := fs.String("out", "", "directory for the backup files (required)")
	if err := fs.Parse(args); err != nil {
		return 2
	}
	if *out == "" {
		fmt.Fprintln(os.Stderr, "backup: --out is required")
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
	path, err := st.Backup(context.Background(), *out, time.Now(), keepBackups)
	if err != nil {
		fmt.Fprintln(os.Stderr, err)
		return 1
	}
	fmt.Println("backup written to", path)
	return 0
}
