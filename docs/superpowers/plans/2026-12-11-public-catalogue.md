# Public Catalogue Page Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A public, read-only catalogue at the site root with search, category tabs, Hindi, prices, photos and "Ask on WhatsApp", plus a QR code to it on the shop tablet.

**Architecture:** The Go server renders HTML with `html/template` (like `/app`) from one new store read that selects only visible rows and public columns. The page has its own per-IP limiter. The Android display screen draws a QR code of `BuildConfig.SERVER_URL` with the existing `qrBitmap`.

**Tech Stack:** Go 1.26 stdlib (`net/http`, `html/template`, `database/sql` + SQLite), Kotlin/Compose, ZXing core (already present).

**Spec:** `docs/superpowers/specs/2026-12-11-public-catalogue-design.md`

## Global Constraints

- Plain commit messages, no AI trailer. Never commit secrets, `.env`, DB files, keys, `key.properties`, `*.jks`.
- Server: push only after `go test ./...` (in `server/`) has reported a pass.
- Android: push only after `./gradlew lint testDebugUnitTest` plus the instrumented tests (GitHub CI, `verify/*` branch) have passed. Use the shared Gradle lock and low-memory flags from `.superpowers/sdd/2026-12-10-shopfront-2-android/parallel-rules.md`.
- Shop values: name "Pooja Book Dipo"; WhatsApp `918318992679` (wa.me form); Directions `https://share.google/gvgFlveWhrnH7J1Cg`.
- Never in the public HTML: hidden or deleted categories/products/photos, `updated_by` / names, stock, barcode, price history.
- Unknown paths keep the JSON 404; `/app` and every `/api/v1/...` route are unchanged.
- No JS framework, no web fonts, no new Go or Android dependencies.
- Anything on the Oracle VM (env file, deploy) waits for Shaurya's go-ahead.

## Review Focus

1. Search text with SQL `LIKE` wildcards (`%`, `_`) or quotes: `q=100%` must match literally and never error. Test in Task 2.
2. A product in a hidden category reached by `?c=<hidden id>`: shows nothing from that category (not a 500, not the items). Test in Task 2.
3. Hindi page for a product with no `name_hi`: falls back to `name_en` in the list and in the WhatsApp text. Test in Task 3.
4. `page=0`, `page=-3`, `page=abc`, huge `page`: treated as page 1 or an empty last page, never an error. Test in Task 3.
5. WhatsApp text with `&`, `#`, `?` or Hindi in the name: URL-encoded so the chat opens with the whole sentence. Test in Task 3.

---

### Task 1: Shop settings in config

**Files:**
- Modify: `server/internal/config/config.go`
- Test: `server/internal/config/config_test.go`

**Interfaces:**
- Produces: `Config.ShopName string`, `Config.ShopWhatsApp string` (digits only, as given, e.g. `918318992679`), `Config.ShopMapsURL string`.

- [ ] **Step 1: Write the failing tests**

`TestLoad_ShopDefaults`: with only the required vars set, `ShopName == "Pooja Book Dipo"`, `ShopWhatsApp == ""`, `ShopMapsURL == ""`, no error.
`TestLoad_ShopValues`: `SHOP_NAME=" X Store "`, `SHOP_WHATSAPP=" 918318992679 "`, `SHOP_MAPS_URL="https://share.google/abc"` → trimmed values.
`TestLoad_ShopWhatsAppDigitsOnly`: `SHOP_WHATSAPP="+91 83189-92679"` → error mentioning `SHOP_WHATSAPP` (wa.me needs digits only).

- [ ] **Step 2: Run** `cd server && go test ./internal/config/` → FAIL (fields undefined).
- [ ] **Step 3: Implement** the three optional fields in `Load`: trim; default name `"Pooja Book Dipo"`; reject a non-empty `SHOP_WHATSAPP` that is not all ASCII digits.
- [ ] **Step 4: Run** `go test ./internal/config/` → PASS.
- [ ] **Step 5: Commit** `Config: optional shop name, WhatsApp number and maps link for the public page`

### Task 2: Public catalogue read in the store

**Files:**
- Create: `server/internal/store/public.go`
- Test: `server/internal/store/public_test.go`

**Interfaces:**
- Consumes: existing `Store`, `mustCat`, `mustProd`, `testPhoto`, `testActor` test helpers.
- Produces:

```go
const PublicPageSize = 60

type PublicQuery struct {
	CategoryID string // "" = all visible categories
	Search     string // raw user text; "" = no filter
	Page       int    // 1-based; values < 1 are treated as 1
}

type PublicCategory struct {
	ID, NameEN   string
	NameHI       *string
	DisplayStyle string // "TILES" | "PRICE_LIST"
}

type PublicProduct struct {
	ID, CategoryID, NameEN string
	NameHI                 *string
	PricePaise             int64
	Unit                   string
	PackSize               *string
	MrpPaise               *int64
	IsFeatured             bool
	DisplayStyle           string  // its category's
	ShaThumb, ShaMedium    *string // first live photo by position; nil when none
}

type PublicPage struct {
	Categories []PublicCategory // all visible, for the tabs
	Products   []PublicProduct  // this page, at most PublicPageSize
	HasMore    bool
}

func (s *Store) PublicCatalog(ctx context.Context, q PublicQuery) (PublicPage, error)
```

- [ ] **Step 1: Write the failing tests** (in `public_test.go`)
  - `TestPublicCatalog_OnlyVisible`: visible cat A with products p1 (visible), p2 (`IsHidden`), p3 (deleted via `DeleteProduct`); hidden cat B (`PatchCategory` IsHidden) with visible p4 → `Categories` = [A], `Products` IDs = [p1].
  - `TestPublicCatalog_HiddenCategoryByID`: `PublicQuery{CategoryID: B.ID}` → no products, no error (Review Focus 2).
  - `TestPublicCatalog_Order`: featured product first, then by category `sort_order`, then `name_en`.
  - `TestPublicCatalog_FirstLivePhoto`: live photos at positions 1 and 2, plus a deleted one at position 0: `ShaThumb` is position 1's (the deleted position 0 is skipped); a product whose only photo is deleted has `ShaThumb == nil`.
  - `TestPublicCatalog_SearchAllWords`: "Blue gel pen" and "Blue pencil" with `Search: "blue gel"` → only the first; case-insensitive (`"BLUE"` matches); matches `name_hi` and `search_aliases`.
  - `TestPublicCatalog_SearchWildcardsLiteral`: products "100% cotton" and "1000 pins"; `Search: "100%"` → only "100% cotton"; `Search: "a_b"` and `Search: "'"` → no error (Review Focus 1).
  - `TestPublicCatalog_Paging`: 61 visible products → page 1 has 60 and `HasMore`; page 2 has 1 and `!HasMore`; `Page: 0` equals page 1; page 9 → empty, `!HasMore`.
- [ ] **Step 2: Run** `go test ./internal/store/ -run PublicCatalog` → FAIL (undefined).
- [ ] **Step 3: Implement** `PublicCatalog` in `public.go`: one query for categories (`deleted = 0 AND is_hidden = 0`, order `sort_order, name_en`), one for products joined to visible categories, selecting only the `PublicProduct` columns, with the first live photo by a correlated subquery (`ORDER BY position LIMIT 1`). Search: split on whitespace; for each word `AND (lower(p.name_en) LIKE ? ESCAPE '\' OR lower(coalesce(p.name_hi,'')) LIKE ? ESCAPE '\' OR lower(coalesce(p.search_aliases,'')) LIKE ? ESCAPE '\')` with `%`, `_`, `\` escaped and the word lower-cased. Fetch `PublicPageSize+1` rows at `OFFSET (page-1)*PublicPageSize` to set `HasMore`. Add `// ponytail: LIKE scan; add FTS past ~10k products`.
- [ ] **Step 4: Run** `go test ./internal/store/` → PASS (all store tests).
- [ ] **Step 5: Commit** `Store: public catalogue read with only visible rows and public columns`

### Task 3: Public page handler, template and routes

**Files:**
- Create: `server/internal/api/public.go`, `server/internal/api/publicpage.html`
- Modify: `server/internal/api/server.go` (struct field + routes)
- Test: `server/internal/api/public_test.go`

**Interfaces:**
- Consumes: `Store.PublicCatalog`, `PublicQuery`, `PublicPage` (Task 2); `Config.ShopName`, `ShopWhatsApp`, `ShopMapsURL` (Task 1); `newLimiter`, `clientIP`, `tooMany` (existing).
- Produces: `app.publicLim *limiter` = `newLimiter(120, 30)`; routes `GET /{$}` → `a.publicPage` and `GET /robots.txt` → `a.robots`, both behind `a.publicLimit(...)` (same shape as `ipLimit`, using `publicLim`).
- Helpers in `public.go` (unit-tested directly):
  - `func rupees(paise int64) string`: `7000`→`"₹70"`, `1250`→`"₹12.50"`, `5`→`"₹0.05"`.
  - `func unitSuffix(unit string, hindi bool) string`: PIECE→`""`; METRE/SHEET/PACK/DOZEN/KG → `"/ metre"`, `"/ sheet"`, `"/ pack"`, `"/ dozen"`, `"/ kg"`; Hindi: `"/ मीटर"`, `"/ शीट"`, `"/ पैक"`, `"/ दर्जन"`, `"/ किलो"`.
  - `func waLink(number, text string) string`: `"https://wa.me/" + number + "?text=" + url.QueryEscape(text)`; `""` when number is empty.
  - `func askText(name string, pricePaise int64, hindi bool) string`: EN `Hi, do you have <name> (₹70)?`; price 0 → `Hi, do you have <name>?`; HI `नमस्ते, क्या आपके पास <name> (₹70) है?` / without price `नमस्ते, क्या आपके पास <name> है?`.

Page rules (from the spec; the HTML structure and CSS are the builder's): shop name header with **Message us** (`Hi, I'm looking for ` / `नमस्ते, मुझे चाहिए: `) and a हिंदी/English switch; a search form (`GET /`, field `q`, keeps `lang`); tabs "All" + each category (`?c=<id>`, keep `lang`); products in a TILES style (medium photo) or PRICE_LIST style (row, thumb if any) by `DisplayStyle`; price with `unitSuffix`, `pack_size` when set, MRP struck when `MrpPaise > PricePaise`, "Ask for price" / "दाम पूछें" when price is 0; **Ask on WhatsApp** per product; "More" link to `page+1` when `HasMore`; empty search message `Nothing found for "<q>". Ask us on WhatsApp` with Message us pre-filled `Hi, I'm looking for <q>`; footer with name, Directions (only when `ShopMapsURL` set), WhatsApp number. Images `/media/<sha>.webp`, `loading="lazy"`, width and height set. Hindi (`lang=hi`): Hindi UI strings, `name_hi` else `name_en`. `<title>` = shop name (+ " – <category>" on a category tab). Root and category tabs get `<link rel="canonical" href="<PublicBaseURL>/[?c=id]">`; with `q` or page > 1 add `<meta name="robots" content="noindex">`. Response headers: `Content-Type: text/html; charset=utf-8`, `Cache-Control: public, max-age=60`. `page` parsing: non-numeric or < 1 → 1. `robots.txt`: `text/plain`, body `User-agent: *\nAllow: /\n`.

- [ ] **Step 1: Write the failing tests** (`public_test.go`, using `newTestServerMedia` and seeding through the store with a test actor named "Asha")
  - `TestPublic_NoAuthAndHeaders`: `GET /` without a token → 200, `text/html`, `Cache-Control: public, max-age=60`.
  - `TestPublic_HidesPrivate`: body contains visible product name; does not contain hidden product name, hidden category name, deleted product name, "Asha", the barcode `"8901234567890"`, or the stock number `"987"` set on the visible product.
  - `TestPublic_EscapesNames`: a product named `<script>alert(1)</script>` appears as `&lt;script&gt;`, never raw.
  - `TestPublic_SearchAndCategory`: `/?q=stapler` lists only matching; `/?c=<id>` only that category; both carry `noindex`; `/` has no `noindex` and has the canonical link.
  - `TestPublic_PageParam`: `/?page=0`, `/?page=-3`, `/?page=abc` → 200 and same products as `/`; `/?page=999` → 200, no products, no "More" (Review Focus 4).
  - `TestPublic_WhatsApp`: with `ShopWhatsApp: "918318992679"`, product `Pens & Pins #2?` at ₹70: body has `https://wa.me/918318992679?text=` + `url.QueryEscape("Hi, do you have Pens & Pins #2? (₹70)?")` (html-escaped `&amp;` as the template renders it). With `ShopWhatsApp: ""` → no `wa.me` in body (Review Focus 5).
  - `TestPublic_Hindi`: `/?lang=hi`: product with `name_hi` shows it; product without shows `name_en`, and its WhatsApp text is the Hindi sentence with `name_en` (Review Focus 3).
  - `TestPublic_PriceDisplay`: ₹70 with MRP ₹75 shows both and the MRP inside `<s>`; MRP ≤ price not shown; price 0 shows "Ask for price"; SHEET shows `/ sheet`.
  - `TestPublic_RateLimitSeparate`: 31 quick `GET /` from one IP → the 31st is 429 *and* `POST /api/v1/auth/google` from the same IP is not 429 (sign-in limiter untouched).
  - `TestPublic_RobotsAndRoutes`: `/robots.txt` 200 `text/plain` `Allow: /`; `/nope` still the JSON 404; `/app` still 200.
  - `TestRupees`, `TestUnitSuffix`, `TestAskText`: the exact values listed under Interfaces.
- [ ] **Step 2: Run** `go test ./internal/api/ -run 'Public|Rupees|UnitSuffix|AskText'` → FAIL.
- [ ] **Step 3: Implement** `public.go` (helpers, `publicLimit`, `publicPage`, `robots`; template embedded like `apppage.html`), `publicpage.html`, and in `server.go` add `publicLim: newLimiter(120, 30)` and the two routes above the `"/"` catch-all.
- [ ] **Step 4: Run** `go test ./...` (in `server/`) → PASS, and `go vet ./...` clean.
- [ ] **Step 5: Look at it.** Temporarily make one test write the rendered body to `/tmp/claude-1000/s/453537649465/scratchpad/public.html`, open it at phone width and check tabs, prices, buttons and Hindi; then remove that line.
- [ ] **Step 6: Commit** `Public catalogue page at the site root, with search, tabs, Hindi and Ask on WhatsApp`

### Task 4: "Browse from home" QR code on the tablet

**Files:**
- Modify: `android/app/src/main/kotlin/com/shaurya/shopfront/display/HomeScreen.kt` (header row near `LanguageToggle`)
- Modify: `android/app/src/main/res/values/strings.xml`, `values-hi/strings.xml` (`display_browse_home`: "Browse from home" / "घर से देखें")
- Test: `android/app/src/androidTest/kotlin/com/shaurya/shopfront/display/DisplayFlowsTest.kt`

**Interfaces:**
- Consumes: `qrBitmap(text: String, size: Int = 512): Bitmap` from `owner/admin/DevicesScreen.kt`; `BuildConfig.SERVER_URL`.

- [ ] **Step 1: Write the failing test** `homeShowsBrowseFromHomeQr`: on the display home, a node with tag `"browse-qr"` exists and the text "Browse from home" is displayed.
- [ ] **Step 2: Compile** `./gradlew :app:assembleDebugAndroidTest` (under the lock); the test is run on CI.
- [ ] **Step 3: Implement**: in the header row, a small (≈96 dp) `Image` of `qrBitmap(BuildConfig.SERVER_URL)` remembered once, tag `"browse-qr"`, with the caption; not clickable; must not cover the product grid.
- [ ] **Step 4: Run** `./gradlew lint testDebugUnitTest assembleDebug assembleDebugAndroidTest` in batches → BUILD SUCCESSFUL, 0 lint errors.
- [ ] **Step 5: Commit** `Tablet shows a Browse from home QR code of the public page`

### Task 5: Ship (asks Shaurya first)

- [ ] **Step 1:** Push `main` to `verify/android-<n>`; wait for both emulator jobs and server CI to pass; then push `main`.
- [ ] **Step 2: Ask Shaurya** before touching the VM. With approval: back up `/etc/shopfront/env`, append `SHOP_NAME=Pooja Book Dipo`, `SHOP_WHATSAPP=918318992679`, `SHOP_MAPS_URL=https://share.google/gvgFlveWhrnH7J1Cg`, deploy the server the way `deploy/README.md` describes, restart `shopfront` only (never `echs-api` / `echs-caddy`).
- [ ] **Step 3: Verify live:** `/healthz` → `{"ok":true,"db":true}`; `/` shows the 28 products; `/?q=stapler` finds Kangaro; a WhatsApp button opens `wa.me/918318992679` with text; `/nope` is still JSON 404; `echs-api` and `echs-caddy` still active.
