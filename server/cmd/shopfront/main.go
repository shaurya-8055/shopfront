package main

import (
	"context"
	"errors"
	"fmt"
	"log/slog"
	"net/http"
	"os"
	"os/signal"
	"syscall"
	"time"

	"github.com/shaurya-8055/shopfront/server/internal/api"
	"github.com/shaurya-8055/shopfront/server/internal/auth"
	"github.com/shaurya-8055/shopfront/server/internal/config"
	"github.com/shaurya-8055/shopfront/server/internal/store"
)

func main() {
	if len(os.Args) > 1 {
		switch os.Args[1] {
		case "publish-apk":
			os.Exit(publishAPK(os.Args[2:]))
		case "backup":
			os.Exit(backupDB(os.Args[2:]))
		}
	}
	cfg, err := config.Load(os.Getenv)
	if err != nil {
		fmt.Fprintln(os.Stderr, err)
		os.Exit(1)
	}
	log := slog.New(slog.NewJSONHandler(os.Stdout, nil))
	slog.SetDefault(log)

	if err := os.MkdirAll(cfg.MediaDir, 0o755); err != nil {
		fmt.Fprintln(os.Stderr, err)
		os.Exit(1)
	}

	st, err := store.Open(cfg.DBPath)
	if err != nil {
		fmt.Fprintln(os.Stderr, err)
		os.Exit(1)
	}
	defer st.Close()

	srv := &http.Server{
		Addr: "127.0.0.1:" + cfg.Port, // Caddy proxies here; never exposed directly
		Handler: api.New(api.Deps{
			Store: st, Config: cfg, Now: time.Now,
			Verifier: auth.NewGoogleVerifier(cfg.GoogleClientIDs),
		}),
		ReadTimeout:  30 * time.Second,
		WriteTimeout: 30 * time.Second,
	}

	ctx, stop := signal.NotifyContext(context.Background(), syscall.SIGTERM, os.Interrupt)
	defer stop()
	go purgeIdempotency(ctx, st, log)
	done := make(chan struct{})
	go func() {
		defer close(done)
		<-ctx.Done()
		shutdownCtx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
		defer cancel()
		if err := srv.Shutdown(shutdownCtx); err != nil {
			log.Error("shutdown failed", "err", err)
		}
	}()

	log.Info("listening", "addr", srv.Addr)
	if err := srv.ListenAndServe(); !errors.Is(err, http.ErrServerClosed) {
		log.Error("server failed", "err", err)
		os.Exit(1)
	}
	<-done // ListenAndServe returns immediately on Shutdown; wait for draining to finish
	log.Info("stopped")
}

// purgeIdempotency forgets idempotency keys older than 30 days, at startup and then daily, until ctx ends.
func purgeIdempotency(ctx context.Context, st *store.Store, log *slog.Logger) {
	tick := time.NewTicker(24 * time.Hour)
	defer tick.Stop()
	for {
		if _, err := st.IdemPurge(ctx, time.Now().Add(-30*24*time.Hour)); err != nil && ctx.Err() == nil {
			log.Error("idempotency purge failed", "err", err)
		}
		select {
		case <-ctx.Done():
			return
		case <-tick.C:
		}
	}
}
