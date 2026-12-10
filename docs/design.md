# Shop Catalogue: in-store price display for a stationery & gift shop

Design doc, 10 Dec 2026. Working name **Shopfront** (rename freely).
Status: draft for Shaurya's approval. Nothing is built yet.

## 1. Why this exists

Two reasons, both real:

1. **The shop.** Shaurya's family runs a stationery and gift shop. Prices are written by hand;
   there is no billing software. Customers keep asking "how much is this?". An Android tablet
   on the counter that shows every product with a clean photo and its price lets customers
   check for themselves, and gives the family one place where prices live.
2. **The resume.** His biggest portfolio gap is **native Android** (everything so far is
   Flutter). This app puts the hard Android work (offline-first data, background sync,
   CameraX, on-device ML, kiosk mode, measured performance) into a product a real business uses
   every day. It also gives him his first **public Go** code.

**Success looks like:** the tablet runs in the shop every day; family members add and change
prices without calling Shaurya; and the README carries measured numbers (cold start, jank,
APK size, background-removal speed, real usage) instead of claims.

## 2. Goals, non-goals, anti-goals

**Goals (phase 1)**
- Customers browse the whole catalogue on a locked counter tablet: categories, search, product
  photos, price.
- Family members (and Shaurya from college) add products and change prices from their phones.
- Adding a product = take 1–4 photos; the app removes the background on the phone and puts the
  item on clean white. A quick touch-up fixes bad cutouts.
- Everything keeps working when the shop's internet drops.
- Runs for **₹0/month**: Shaurya's existing Oracle Cloud Always Free VM, no paid services.
- Built so that phase 1.5 (public web catalogue + "Ask on WhatsApp") and phase 2 (ordering)
  can be added without redoing the data.

**Non-goals (phase 1)**
- Ordering, cart, payments, delivery, customer accounts (phase 2).
- Public website (phase 1.5).
- Billing / point of sale at the counter, invoices, GST.
- Accurate stock tracking (an optional stock number exists, nothing depends on it).
- Product variants (colours/sizes): each variant is its own product.
- AI-generated extra angles or 360° spins: photos must show the real item.
- iOS, desktop.

**Anti-goals (a failure even if it "works")**
- The tablet ever shows a blank or broken screen to a customer because the server or internet
  is down.
- A family member can't add a product without Shaurya's help.
- A customer can leave the catalogue app and use the tablet for anything else.
- A wrong price shown because two edits fought and the older one won silently.
- Monthly bills, or a dependency that can start charging without warning.

## 3. Users

| Who | Device | Does |
|---|---|---|
| **Customer** | Counter tablet (display mode) | Browses, searches, taps a product to see photos and price. No login. |
| **Family member** (owner role) | Their own Android phone (owner mode) | Adds products, takes photos, changes prices, hides items. Likely prefers Hindi, big buttons. |
| **Shaurya** (admin role) | His phone, sometimes from college | Everything owners do, plus: approves family accounts, pairs the tablet, bulk price changes, sees tap stats. |

## 4. Constraints

- **Cost:** ₹0/month. Hosting on the existing Oracle Always Free VM that already runs the
  SynClock API behind Caddy. No Firebase billing account, no paid storage, no SMS OTP.
- **Network:** the shop's Wi-Fi/mobile data is unreliable. Both apps must work offline.
- **Users:** family members are not technical. Hindi + English UI.
- **Hardware:** one mid-range Android tablet (Android 10+, 10–11"). Family phones are Android.
- **Time:** no hard deadline (Shaurya's answer). Phase 1 ships **complete**: every feature in
  this doc, including the touch-up brush, bulk price change with undo, tap stats, barcode
  scan-to-check and the benchmarks. Nothing is cut to launch early.
- **Distribution:** **nothing goes on the Play Store** (Shaurya's decision). Both the owner app
  and the display app are installed as a signed APK downloaded from the shop's server, and they
  update themselves (section 11a).
- **Oracle caveat:** Always Free instances that stay nearly idle can be reclaimed. Check the VM's
  CPU graph; upgrading the account to pay-as-you-go stops reclamation while Always Free
  resources stay free.

## 5. Approaches considered

| | Approach | Trade-off | Decision |
|---|---|---|---|
| A | Firebase (Firestore + Storage + Auth) + Room on device | Least server code. But Cloud Storage now needs the pay-as-you-go plan with a billing account. Shaurya wants mostly free. | Rejected |
| **B** | **Own small API on the existing Oracle VM + Room on device** | ₹0, full control, reuses SynClock's VM and deploy pattern. The server can go down, so the devices must be offline-first (they are, by design). | **Chosen** |
| C | Supabase | Free tier pauses projects after a week of inactivity; a quiet shop week could leave the catalogue dead. | Rejected |

**Server language:** Go (Shaurya's choice). It's small CRUD, so a gentle first public Go project.
It ships as a single static binary with low memory, sitting next to SynClock on the VM.

## 6. Architecture

```
 Family phones (owner mode)            Counter tablet (display mode, kiosk)
 ┌─────────────────────────┐           ┌──────────────────────────────┐
 │ Compose UI              │           │ Compose UI (grid, search,    │
 │ CameraX → ML Kit cutout │           │  detail, idle slideshow)     │
 │ Room (catalogue+outbox) │           │ Room (full catalogue + FTS)  │
 │ WorkManager: push edits │           │ WorkManager: pull changes,   │
 │  + upload photos        │           │  prefetch images, send taps  │
 └───────────┬─────────────┘           └──────────────┬───────────────┘
             │ HTTPS (JSON + WebP uploads)            │ HTTPS
             ▼                                        ▼
       ┌──────────────── Oracle VM (Always Free) ────────────────┐
       │ Caddy (TLS) ─┬─ /api/* → Go API (systemd)               │
       │              └─ /media/* → photos on disk (immutable)   │
       │ SQLite file  ·  nightly backup → Oracle Object Storage  │
       └─────────────────────────────────────────────────────────┘
```

**Key rule:** the server is the shared truth; each device's Room database is what the UI reads.
The UI never waits on the network to show the catalogue.

## 7. Data model

All money is **integer paise**. All IDs are **UUIDv7 strings generated on the device**, so
products can be created offline and retried without duplicates.

**categories**: `id, name_en, name_hi, sort_order, display_style (TILES | PRICE_LIST),
is_hidden, updated_at, updated_by, seq, deleted`

**products**: `id, category_id, name_en, name_hi (optional), search_aliases (optional, e.g.
"copy, notebook, register"), price_paise, unit (PIECE default | METRE | SHEET | PACK |
DOZEN | KG; shown as "₹2 / metre" when not PIECE), pack_size (optional, e.g. "pack of 10"),
mrp_paise (optional; shown struck through when higher
than price), barcode (optional, unique when present), stock_qty (optional, nullable),
is_featured, is_hidden, updated_at, updated_by, seq, deleted`

**photos**: `id, product_id, position (0 = cover), sha_thumb, sha_medium, sha_full, width,
height, created_at, seq, deleted`. Files live at `/media/<sha>.webp`. Content-addressed, so they
can be cached forever.

**price_changes**: `id, product_id, old_paise, new_paise, changed_by, changed_at, bulk_id
(nullable)`. Append-only. Every price change, single or bulk, writes a row.

**users**: `id, google_sub, email, display_name, role (OWNER | ADMIN), status (PENDING |
ACTIVE | DISABLED), created_at`

**devices**: `id, kind (DISPLAY), name, token_hash, paired_by, created_at, last_seen_at,
revoked_at`

**sessions**: `id, user_id, token_hash, created_at, expires_at, revoked_at`

**tap_counts**: `product_id, day (YYYY-MM-DD, shop local time), count`. The tablet aggregates
locally and uploads counts once a day. No per-tap events, no customer data.

**seq**: one global counter. Every insert, update or delete of a category, product or photo
takes the next `seq`. This drives sync (section 8).

`deleted` is a tombstone flag, so deletions sync to devices.

## 8. Sync

**Pull (both apps):** `GET /api/v1/changes?since=<seq>&limit=500` returns every category,
product and photo row with `seq > since`, in `seq` order, plus `next` and `has_more`. The device
upserts them into Room in one transaction and stores `next` as its cursor. A brand-new device
starts at `since=0`.

When it pulls:
- **Display tablet:** every 2 minutes while in the foreground, on app resume, and right after
  boot. A WorkManager periodic job (15-minute minimum) is the safety net.
- **Owner app:** on app open, on pull-to-refresh, and after its own outbox drains.

**Push (owner app):** every edit goes into a Room **outbox** table first (`op_id` UUID, type,
payload, created_at, attempts) and the UI updates from Room immediately. A WorkManager unique
job (`NetworkType.CONNECTED`, exponential backoff) sends outbox entries in order. Each request
carries `Idempotency-Key: <op_id>`. The server remembers processed op IDs for 30 days, so a
retry after a timeout never applies twice.

**Writes carry only the fields that changed** (`PATCH`-style body), never the whole row. So a
name edit made offline can't carry an old price back over a newer one.

**Conflicts:**
- Ordinary fields (name, category, hidden, MRP, stock, unit): last write wins per field,
  decided by arrival at the server (the server assigns `seq`).
- **Price is guarded.** A price change also sends `base_price_paise` (the price the editor saw).
  If the server's current price differs, it refuses only the price part with `409 price_conflict`
  and returns the current price, who set it and when. The owner app asks: "Price was changed to
  ₹Y by <name> at <time>. Keep ₹Y or set ₹X?" An older price can never silently win.
- Every accepted price change is in `price_changes`. The owner app shows "changed by <name>,
  <time>" on each product.

**Outbox failure handling:**
- **Retryable** (network error, timeout, 5xx, 429): retry with exponential backoff; order is
  kept.
- **Auth** (401 session expired or revoked, 403 user pending or disabled): **pause** the whole
  queue, nothing is dropped, and show a sign-in / "waiting for approval" banner. Resume after.
- **Permanent** (409 price_conflict, 409 duplicate_barcode, 404/410 product deleted, 422
  validation): the entry moves to a **"Needs attention"** list with a plain-language reason
  and a fix action (resolve price, change barcode, discard). It stops blocking the queue.
  Later entries for the **same product** wait behind it; entries for other products continue.
- The server returns a machine-readable `error.code` so the app can tell these apart.

**Why polling, not sockets:** one shop and a few devices, small payloads, rare changes. Polling
has no connection to drop, which suits a tablet on flaky Wi-Fi. SynClock made the same choice.
FCM push "catalogue changed" can be added later for instant updates. It is free, but it is not
needed for v1.

## 9. Photo pipeline (owner app)

1. **Capture:** a CameraX preview with a guide overlay ("Front", "Back", "Side", "Detail").
   1 photo is required, up to 4. Tap to focus; flash off by default (glare).
2. **Cut out:** Google ML Kit **Subject Segmentation** (on-device; the model downloads once
   through Google Play services) returns the foreground. If it finds no subject, or the subject
   covers less than ~5% of the frame, skip the cutout and keep the original photo
   auto-cropped, with a note "couldn't cut out, check this one".
3. **Compose:** place the cutout centred on pure white (#FFFFFF), square canvas, ~8% padding,
   optional soft drop shadow (on by default, so items don't look pasted).
4. **Touch-up (optional):** a brush with Erase / Restore over the mask, plus undo. Needed for
   glass, transparent packaging, shiny wrap and thin items like pens.
5. **Encode on the phone:** WebP in 3 sizes: thumb 320 px, medium 800 px, full 1600 px
   (quality ~80). Compute SHA-256 of each.
6. **Save and upload:** save locally, show it immediately, then a WorkManager job uploads the
   files (`PUT /api/v1/media/<sha>`, idempotent because the name *is* the hash) and finally
   records the photo row through the outbox.

Also record on-device timings (capture → white-background ready) and whether the user
touched up, for the README numbers.

**Not doing:** AI-generated angles, 360° spins, server-side image processing.

## 10. Display app (counter tablet)

**Home**
- Search bar on top. Room **FTS4** over name_en, name_hi and search_aliases; works offline;
  results as you type.
- Category chips.
- `TILES` categories (gifts) show a photo grid. `PRICE_LIST` categories (pens, refills, small
  stationery) show a compact two-column "name … ₹price" list.
- A "Featured" row at the top.

**Product detail:** a swipeable photo pager (medium size; full size on pinch-zoom), name, price,
MRP struck through if higher, "Ask at counter" footer. Returns home after 60 s with no touch.

**Idle mode:** after 90 s with no touch, a full-screen slideshow of featured products with
prices. A touch returns home.

**Offline:** reads only from Room plus the image disk cache. After every sync, prefetch every
thumb and medium image into the Coil disk cache (sized ~500 MB). A small "Last updated 10:42"
label appears in the corner only when the last sync is older than 30 minutes.

**Tap counts:** opening a product increments a local counter. The daily upload goes to
`POST /api/v1/taps` with the device token.

**Language:** a हिंदी / English toggle on the home screen, defaulting to the shop's choice.

**Scan to check price:** a "Scan" button on the home screen. A customer holds a barcode up to
the tablet's front camera (CameraX + ML Kit barcode scanning) and the matching product opens.
If no product has that barcode, show "Ask at the counter". The camera turns off when the scan
screen closes or after 20 s.

## 11. Kiosk mode

- The tablet is set up **once** as a **device owner** (via
  `adb shell dpm set-device-owner …` on a freshly reset tablet with no Google account added
  yet). The display app then enters **lock task mode**: no home button, no notifications, no
  other apps.
- Starts on boot (`BOOT_COMPLETED`); keeps the screen on during shop hours (a setting, e.g.
  09:00–21:00) and lets it sleep outside them.
- Hidden exit: 5 taps in the top-left corner within 3 s, then an **admin PIN**. The PIN is set
  at pairing; the server stores only a hash and sends it to the paired tablet.
- **Updates:** see 11a. As device owner, the tablet installs updates **silently** (no prompt).
- **Fallback** if device-owner setup is impossible on that tablet: Android screen pinning
  (weaker; the exit is a gesture plus PIN), and updates then need a tap on the install prompt.

## 11a. Distribution and self-update (no Play Store)

- **One APK, signed with one release key**, used for every build forever. A different key means
  Android refuses the update, so the keystore and passwords are kept outside the repo and backed
  up.
- **Download page:** `https://<host>/app` shows a "Download" button and short Hindi + English
  install steps ("allow install from this source"). The APK is served by Caddy from
  `MEDIA_DIR/app/`.
- **Release feed:** `GET /api/v1/app/latest` returns `{versionCode, versionName, url, sha256,
  notes, minSupportedVersionCode}`. Publishing a release means: upload the APK and update the
  feed (one admin-only endpoint or a small script on the VM; builder's call).
- **Owner app:** checks the feed on launch (at most once every 6 h). If newer, it shows an
  "Update available" banner. If the installed version is below `minSupportedVersionCode`, it
  shows a blocking screen. The update downloads in the background with WorkManager, the app
  **checks the SHA-256 before installing**, then opens the system installer through
  `PackageInstaller` (needs `REQUEST_INSTALL_PACKAGES`; fine outside Play).
- **Display tablet:** same check, every night outside shop hours. As device owner, it installs
  through a `PackageInstaller` session with no prompt and relaunches into kiosk mode.
- **Safety:** a download whose hash doesn't match is deleted and never installed. The server only
  serves APKs whose hash is in the feed.

## 12. Owner app

- **Sign-in:** Google Sign-In (Credential Manager). The Android OAuth client is registered with
  the **release key's SHA-1** (there is no Play App Signing key, since the app isn't on Play). The server verifies the Google ID token and
  creates the user as `PENDING`; Shaurya approves in the admin screen. The first user (whose
  email matches `ADMIN_EMAIL` in the server config) becomes ADMIN automatically. Sessions are
  opaque random tokens (stored hashed), valid 90 days, revocable. No JWT and no refresh-token
  rotation: one shop, few users, and revocation is just a row update.
- **Catalogue screen:** the same data as the tablet, plus hidden items, edit buttons and
  "changed by" info.
- **Add product:** scan a barcode (optional; if the barcode exists, open that product) →
  photos → name (Hindi optional) → category → price (+ optional MRP, stock) → Save. Target:
  under 60 seconds per product.
- **Change price:** tap a product → price field → Save. Two taps, big number keypad.
- **Bulk price change (admin):** choose a category → "+₹X" or "+Y%" → rounding (₹1 / ₹5 / ₹10)
  → **preview list with old → new** → confirm. Applied server-side in one transaction; one
  `bulk_id` on every price_changes row; undo by bulk_id within 24 h. **Undo skips any product
whose price was changed again after the bulk change**; the undo preview lists those as "kept,
changed by <name> since" so nothing newer is silently reverted.
- **Hide / unhide** a product (out of stock, seasonal).
- **Admin screens:** approve/disable users; pair a display tablet (shows a one-time QR; the
  tablet scans it and receives a device token); view tap counts (top products this week).
- **Language:** Hindi + English, following the phone's language, with an override.

## 13. Go API

- Go 1.23+, **standard library `net/http`** with method+path routing; no web framework.
- **SQLite** via `modernc.org/sqlite` (pure Go, no CGO; cross-compiles to the VM's
  architecture). WAL mode, one writer. Migrations are numbered `.sql` files embedded with
  `embed`, applied by a ~30-line runner using `PRAGMA user_version`.
- Google ID token check via `google.golang.org/api/idtoken`.
- Logging with `log/slog` (JSON). `GET /healthz` checks that the DB answers.
- Config from environment variables (`DB_PATH`, `MEDIA_DIR`, `ADMIN_EMAIL`,
  `GOOGLE_CLIENT_IDS`, `PORT`). Refuses to start if a required one is missing (lesson from
  SynClock's deploy).

**Endpoints (v1)**

| Method & path | Who | What |
|---|---|---|
| `POST /api/v1/auth/google` | anyone | ID token → session (PENDING users get a "waiting for approval" response) |
| `POST /api/v1/auth/logout` | owner | revoke session |
| `GET /api/v1/changes?since=&limit=` | owner, display | sync feed (section 8) |
| `PUT /api/v1/categories/{id}` | owner | create/update (upsert) |
| `PUT /api/v1/products/{id}` | owner | create/update; price change writes price_changes |
| `DELETE /api/v1/products/{id}` | owner | tombstone |
| `PUT /api/v1/products/{id}/photos/{photoId}` | owner | record photo row (files uploaded first) |
| `DELETE /api/v1/photos/{photoId}` | owner | tombstone |
| `PUT /api/v1/media/{sha}` | owner | upload WebP; rejected if body hash ≠ sha, not WebP, or > 2 MB |
| `GET /api/v1/products/{id}/price-history` | owner | price_changes rows |
| `POST /api/v1/bulk-price/preview` · `/apply` · `/undo` | admin | section 12 |
| `GET/PATCH /api/v1/users` | admin | list / approve / disable |
| `POST /api/v1/devices/pair` · `DELETE /api/v1/devices/{id}` | admin | pair / revoke tablet |
| `POST /api/v1/taps` | display | daily counts |
| `GET /api/v1/stats/top-products?days=7` | admin | from tap_counts |
| `GET /healthz` | anyone | liveness + DB |

Every write takes `Idempotency-Key`. Owner endpoints need a session; the display token can only
call `changes` and `taps`. A simple per-token rate limit (in memory; there is one process)
guards the API.

**Media** is served by Caddy straight from `MEDIA_DIR` with
`Cache-Control: public, max-age=31536000, immutable`.

## 14. Android app structure

- **One app, two modes** (owner / display), chosen at first launch: "Sign in" (owner) or "Pair
  this tablet" (display). This means one codebase, one APK and one update feed, and display-only
  screens stay behind the pairing.
- Kotlin, Jetpack Compose (Material 3), Hilt, Room (+FTS4), WorkManager, Retrofit/OkHttp +
  kotlinx.serialization, Coil, CameraX, ML Kit (subject segmentation, barcode), DataStore,
  Navigation Compose. minSdk 29, target latest.
- **Packages by feature** inside `:app` (`data/`, `sync/`, `display/`, `owner/`, `camera/`,
  `kiosk/`, `ui/`). Plus the two modules the tooling requires: `:baselineprofile` and
  `:benchmark` (Macrobenchmark). Split into more modules only if build times hurt.
- Paging 3 over Room for the product grid/list (1,000+ items).
- Strings in `values/` and `values-hi/`.

## 15. Testing and CI

- **Go:** `go test ./...` with `httptest` and a temp SQLite file. Cover: sync feed ordering
  and cursors, idempotency (same key twice → one change), the price_changes row on every price
  edit, bulk preview == apply, undo, auth (pending user refused, display token can't write),
  media hash check.
- **Android unit (JVM):** price/rounding math, outbox ordering and retry, change-feed upsert
  (incl. tombstones), idle timers.
- **Room tests:** FTS search in Hindi and English, upsert transaction.
- **Compose UI tests:** add-product flow, price edit, display search → detail → back home on
  timeout.
- **CI (GitHub Actions)**, on every push/PR: Go vet + test; Android lint + unit tests +
  `assembleRelease`. Instrumented/Compose tests run on an emulator job (can be on PRs only if
  slow).
- **Deploy (on push to main, Go changes only):** build a static binary for the VM's
  architecture → scp → `systemctl restart shopfront` → poll `/healthz` → roll back to the
  previous binary on failure (same shape as SynClock's workflow).

## 16. Operations

- **Hosting:** a systemd unit for the Go binary; a new Caddy site block (subdomain) for `/api`
  and `/media`.
- **Backups:** nightly cron: `sqlite3 db ".backup"` (or `VACUUM INTO`) + `rclone sync` of
  `MEDIA_DIR` to Oracle Object Storage (Always Free 20 GB). Keep 14 daily DB copies. Do one
  test restore before launch.
- **Monitoring:** a free uptime check (e.g. UptimeRobot) on `/healthz`. The tablet keeps
  working without the server anyway.
- **Expected size:** ~2,000 products, ~500 with photos × 3 sizes ≈ 1 GB. Far inside free limits.

## 17. Measurements (for README and resume)

| Metric | How |
|---|---|
| Display cold start (ms), with and without Baseline Profile | Macrobenchmark `StartupTimingMetric` on the real tablet |
| Scroll jank on a 1,000-item grid | Macrobenchmark `FrameTimingMetric` |
| Release APK / AAB size | Gradle output, R8 on |
| Cutout time per photo (median, p90) and % needing touch-up | On-device logging in owner app |
| Full sync of the catalogue on a fresh tablet | Timed in-app |
| Real use | Products live, price edits per week by family, daily product opens on the tablet |

Numbers get reported as measured, including bad ones.

## 18. Rollout

1. Server live on the VM; Shaurya's account is admin.
2. Owner app on Shaurya's and family phones, installed from the `/app` download page. Check
   that a self-update works once (publish a test version 2) before the family relies on it.
3. Load the catalogue: categories first, then price lists for small stationery (no photos),
   then photograph ~100 gift items.
4. Set up the tablet: factory reset → device owner → install → pair → kiosk on.
5. One week with the family using it; fix friction; then measure.

## 19. Later phases (not in this build, but the data is ready)

- **Phase 1.5:** a public read-only web catalogue (same API, `changes` feed or a new read
  endpoint) + a QR code on the tablet + "Ask on WhatsApp" per product (a `wa.me` link with the
  product name). No cart.
- **Phase 2:** ordering (stock accuracy, payments, pickup), using tap counts to decide which
  products go online first.

## 20. Left to the builder

Exact screen layouts and visuals (Material 3, large touch targets, white product backgrounds),
library versions, package names, migration numbering, exact error messages, the Coil cache
size, and the tablet sync interval within 1–5 minutes.

## 21. Calls made in this design (check these)

- Server language Go: **Shaurya's decision.** Hosting on the Oracle VM, ₹0: **Shaurya's
  constraint.** Display + owner app, no ordering in phase 1: **Shaurya's decision.** Everything
  in phase 1, no deadline cuts: **Shaurya's decision.** No Play Store; both apps install as an APK
  download: **Shaurya's decision.**
- My calls: SQLite (not Postgres); polling sync, no sockets; field-level last write wins, with
  price guarded by a base-price check (section 8); a "Needs attention" outbox list for writes
  the server refuses for good; bulk undo skips items edited since; a `unit` field (per piece,
  metre, sheet, pack…);
  Google Sign-In with admin approval (no SMS OTP: it costs money); one app with two modes;
  self-update from a release feed with an SHA-256 check (silent on the device-owner tablet);
  device-owner kiosk; prices in paise; 3 WebP sizes made on the phone;
  tap counts aggregated daily; Hindi + English.
