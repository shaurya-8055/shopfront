# Shopfront

API server for a family shop's product catalogue (Go, SQLite). Design: [docs/design.md](docs/design.md).

## Tests

    cd server && go vet ./... && go test -race ./...

## Environment

All required; the server refuses to start if any is empty.

- `DB_PATH` - SQLite file
- `MEDIA_DIR` - photo storage directory
- `ADMIN_EMAIL` - owner's Google account email
- `GOOGLE_CLIENT_IDS` - comma-separated OAuth client IDs
- `PORT`
- `PUBLIC_BASE_URL`

Optional: `SHOP_TZ` (default `Asia/Kolkata`).
