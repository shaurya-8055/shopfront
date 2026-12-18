# Shopfront

**A product catalogue and price display for my family's stationery and gift shop.**
A Go API, a native Android app that works offline, and a public catalogue page, all running for ₹0/month.

[![CI](https://github.com/shaurya-8055/shopfront/actions/workflows/ci.yml/badge.svg)](https://github.com/shaurya-8055/shopfront/actions/workflows/ci.yml)
[![Android](https://github.com/shaurya-8055/shopfront/actions/workflows/android.yml/badge.svg)](https://github.com/shaurya-8055/shopfront/actions/workflows/android.yml)
![Go](https://img.shields.io/badge/Go-1.26-00ADD8?logo=go&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)
![SQLite](https://img.shields.io/badge/SQLite-003B57?logo=sqlite&logoColor=white)

**Live:** https://poojabookdipo.armymedicinesupplier.in

---

## Why it exists

Prices at the shop were written by hand, and customers kept asking "how much is this?".
Shopfront puts every product, with a clean photo and its price, on a tablet at the counter,
and gives the family one place where prices live. They can change a price from their phone,
even with no internet.

## What it does

| Who | Where | What they can do |
|---|---|---|
| **Customer** | Counter tablet (locked kiosk) | Browse categories, search, filter and sort by price, open a product's photos, build a "show at counter" list. No login. |
| **Family member** | Their Android phone | Add products, take photos (the background is removed on the phone), change prices, hide items. Hindi and English. |
| **Admin** | Phone | Everything above, plus approving family accounts, pairing the tablet, bulk price changes with undo, and seeing which products customers open most. |
| **Anyone** | Web browser | Public catalogue page with a cart that sends the order to the shop on WhatsApp. |

## Architecture

```
 Family phones (owner mode)            Counter tablet (display mode, kiosk)
 ┌─────────────────────────┐           ┌──────────────────────────────┐
 │ Compose UI              │           │ Compose UI (grid, search,    │
 │ CameraX → ML Kit cutout │           │  detail, idle slideshow)     │
 │ Room (catalogue+outbox) │           │ Room (full catalogue)        │
 │ WorkManager: push edits │           │ WorkManager: pull changes,   │
 │  + upload photos        │           │  send product taps           │
 └───────────┬─────────────┘           └──────────────┬───────────────┘
             │ HTTPS (JSON + WebP uploads)            │ HTTPS
             ▼                                        ▼
       ┌──────────────── Oracle Cloud VM (Always Free) ──────────┐
       │ Caddy (TLS) ──► Go API (systemd) ──► SQLite             │
       │                 /media: photos on disk, named by hash   │
       │                 scheduled backups (systemd timer)       │
       └─────────────────────────────────────────────────────────┘
```

**The rule:** the server holds the shared truth, and each device's Room database is what its
screen reads. The screen never waits on the network to show the catalogue.

## Engineering highlights

**Offline sync that never loses an edit**
- Every edit on a phone goes into a local **outbox** first, so the screen updates at once.
  WorkManager sends the outbox in order when the network is back, with exponential backoff.
- Each request carries an **`Idempotency-Key`**. The server remembers processed keys, so a
  request retried after a timeout is not applied twice. (Known limit: the write and the key are
  saved in two transactions, so a server crash between them could still apply one retry twice.)
- Devices pull changes from a **change feed** (`GET /api/v1/changes?since=<seq>`), a
  monotonically increasing sequence number that works as a cursor. A new tablet starts at 0.
- Edits send **only the fields that changed**, so an offline name edit can't carry an old
  price back over a newer one.

**A price can never silently go backwards**
- A price change also sends the price the editor *saw*. If someone else changed it in the
  meantime, the server refuses with **`409 price_conflict`** and returns who changed it and when.
  The app then asks which price to keep. This is optimistic concurrency control.
- Every accepted price change is recorded, so each product shows its **price history**.
- **Bulk price changes** (for example "+5% on all notebooks") show a preview first and can be **undone**.

**Go API**
- Go **standard library `net/http`** routing (36 routes), with no web framework, on **SQLite**
  (`modernc.org/sqlite`, no CGO).
- Google Sign-In for the family, and a **pairing code** for the tablet, which gets a revocable device token.
- Strict input validation: unknown JSON keys are rejected, there are body size limits, money is stored as
  integer paise, and errors share one JSON shape. Login and public routes are rate-limited.
- Photos are uploaded to `PUT /api/v1/media/<sha256>`. The file name *is* the hash, so uploads are idempotent
  and the files can be cached forever.
- **159 Go tests**, run with `-race` in CI.

**Native Android (Kotlin)**
- Jetpack Compose, Hilt, Room, WorkManager, CameraX; Android 10+.
- **On-device background removal** with ML Kit Subject Segmentation: the item is placed on a white
  square, with a touch-up brush for bad cutouts, then encoded to WebP in 3 sizes on the phone.
- **Barcode scan** to look up a product.
- **Kiosk mode**: the tablet runs as device owner in lock task mode. It starts on boot,
  and a hidden admin PIN exits it.
- **Self-updating without the Play Store**: the app reads a release feed, downloads the APK, and
  **checks its SHA-256** before installing. A file that doesn't match is deleted.
- Baseline Profile and Macrobenchmark modules; **291 Android tests** (unit and on-device).

## Repository layout

```
server/      Go API (cmd/shopfront, internal/{api,store,auth,config})
android/     Android app: one APK with owner (phone) and display (tablet) modes
deploy/      systemd units, Caddyfile, backup timer, env example
tools/       release script for signed APKs
docs/        design, API reference, setup and release guides
```

## Run the tests

```sh
cd server && go vet ./... && go test -race ./...
cd android && ./gradlew testDebugUnitTest
```

## Configuration

The server refuses to start if any of these is empty:

| Variable | Meaning |
|---|---|
| `DB_PATH` | SQLite file |
| `MEDIA_DIR` | Photo storage directory |
| `ADMIN_EMAIL` | Owner's Google account email |
| `GOOGLE_CLIENT_IDS` | Comma-separated OAuth client IDs |
| `PORT` | Listen port (bound to 127.0.0.1; Caddy proxies to it) |
| `PUBLIC_BASE_URL` | Public URL of the server |

Optional: `SHOP_TZ` (default `Asia/Kolkata`), `SHOP_NAME`, `SHOP_WHATSAPP`, `SHOP_MAPS_URL`, `RCLONE_REMOTE`.
See [`deploy/env.example`](deploy/env.example).

## CI/CD

- **CI**: `go vet` and `go test -race` on every push and pull request.
- **Android**: lint, unit tests and debug and release builds, then the on-device tests on an emulator.
- **Deploy server**: builds the Go binary for ARM64 and deploys it to the VM over SSH.

## Docs

- [Design](docs/design.md): goals, architecture, data model, sync and conflicts, photo pipeline, kiosk mode
- [Server API reference](docs/server-api.md)
- [Server setup](docs/setup.md) · [Tablet setup](docs/tablet-setup.md) · [Releasing the app](docs/release.md)

## How I built this

- **My decisions** (recorded in the [design doc](docs/design.md)): Go for the server, ₹0 hosting on
  my existing Oracle Cloud VM, a counter display plus a family app with no ordering in phase 1, no
  Play Store (signed APKs that update themselves), and shipping phase 1 complete rather than
  cutting features.
- **AI help:** I used Claude Code, an AI coding assistant, to draft the design and plans and to
  write much of the code from those decisions. I reviewed the changes and ran the tests (Go with
  `-race`, Android unit and device tests, all in CI).
- **Known limits are written down**, not hidden: for example the idempotency note above.

## Author

**Shaurya Shakya**: [GitHub](https://github.com/shaurya-8055) · [Portfolio](https://shaurya-8055.github.io/)

## License

MIT — see [LICENSE](LICENSE). Bundled fonts and emoji keep their own licences (SIL OFL 1.1 and MIT), shipped next to them.
