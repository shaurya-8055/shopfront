# Blue website (Plan 1 of the blue redesign) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the public catalogue page with the blue design, add filters and price sort, and add a cart that goes to the shop as one WhatsApp message. The cart has pickup or delivery, and Orders and Profile are kept on the customer's phone.

**Architecture:**
- The Go server keeps rendering the page with `html/template` at `GET /{$}`.
- Static files (CSS, two small ES-module scripts, one font, the 3D icons) are embedded with `go:embed` and served at `GET /assets/{name}` with immutable caching and a `?v=<hash>` cache-buster.
- Everything about the cart is client-side, in `localStorage`.
- The page works without JavaScript: browsing, filters and the per-product Ask link. The script upgrades the cards to cart buttons.

**Tech Stack:**
- Go 1.26: `net/http`, `html/template`, `embed`, SQLite.
- Vanilla JS (ES modules, no build step), tested with `node --test` (Node 22).
- Python PIL, only once, to convert the icons.

**Spec:** `docs/superpowers/specs/2026-12-12-blue-redesign-design.md` (mockup:
`docs/superpowers/specs/2026-12-12-blue-redesign-mockup.html`). Read both. The spec's "Website",
"Design language" and "Settled after the builder check" sections are binding.

## Global Constraints

**Design and copy**
- Palette, exact:
  - royal `#073DAF`, blue `#0866F5`, sky `#B9DCFF`, ice `#F5F9FF`, gold `#FFB83F`, coral `#F47D82`
  - ink `#0B1B3F`, muted `#5B6B8C`, line `#E3ECFA`
  - WhatsApp green `#25D366` only on the WhatsApp mark.
- Font: Plus Jakarta Sans, weights 500–800, served from `/assets/`. Devanagari falls back to the system font. No request to any third-party host (no Google Fonts, no CDN).
- Budgets: the two scripts together ≤ 15 KB, font ≤ 60 KB, each icon ≤ 12 KB.
- Breakpoint: phone layout below 900 px, rail layout at 900 px and up.
- Every new UI string exists in English and Hindi (labels table in Task 3).

**Server**
- Routes unchanged except the new `GET /assets/{name}`. Unknown paths still get the JSON 404. Public page headers stay `Cache-Control: public, max-age=60`, behind the existing `publicLimit`.
- Never on the page: hidden or deleted rows, staff names, stock, barcodes, price history. The existing `TestPublic_HidesPrivate` must keep passing unchanged.

**WhatsApp**
- An empty `SHOP_WHATSAPP` hides the cart, Orders, Send, Ask links, the book-list strip, banner slides 2–3 and Profile's WhatsApp button.
- Send is a plain `<a href="https://wa.me/<number>?text=…">`. Clicking it saves the order and empties the cart.

**Repo rules**
- Plain commit messages, no AI trailer. Never commit secrets, `.env`, DB files or keys.
- Don't push until `go vet ./... && go test -race ./...` (in `server/`) and `node --test server/internal/api/web/` have reported a pass.
- Pushing `main` deploys to the owner's VM: **ask the owner before that push** (Task 6).

## Review Focus

1. **"Ask for price" products (`price_paise = 0`)**:
   - They show no cart button; the Ask link stays.
   - They're excluded from the `u10`/`10to50`/`o50` filters.
   - They sort last in both price sorts.
   - Tests: Task 2 `TestPublicCatalog_ZeroPriceFiltersAndSort`, Task 3 `TestPublic_ZeroPriceNoCart`.
2. **Delivery with a blank or whitespace-only address:** Send is disabled; there's no `href`.
   - Test: Task 4 `canSend` cases. Task 5 wires `canSend` to the button.
3. **Corrupt, old-format or missing `localStorage`:** treated as empty; the page still works.
   - Test: Task 4 `parseList`/`parseProfile` cases.
4. **Empty `SHOP_WHATSAPP`:** no cart, Ask, strip or WhatsApp slides; browsing still works.
   - Test: Task 3 `TestPublic_NoWhatsAppHidesOrdering`.
5. **Cart item whose price changed:** after visiting a page that shows it, the cart and message use the new price. Items not on the page keep their old snapshot.
   - Test: Task 4 `refresh` cases.

---

## File Structure

```
server/internal/api/
  assets.go            NEW  embed web/*, versioned URLs, GET /assets/{name}
  assets_test.go       NEW
  public.go            MOD  params, view model, labels, category icons, unit labels
  publicpage.html      REWRITE  blue layout (no inline <style>; links /assets/site.css)
  public_test.go       MOD  new tests; EscapesNames adjusted
  server.go            MOD  one route line
  web/                 NEW  everything served under /assets/
    site.css
    cart.mjs           pure logic (no DOM): cart, totals, rupees, orderText, canSend, storage parse
    cart.test.mjs      node:test, NOT served
    app.mjs            DOM glue: imports ./cart.mjs
    jakarta.woff2
    pencil.webp notebook.webp books.webp paperclip.webp gift.webp palette.webp memo.webp
    pen.webp label.webp open-book.webp crayon.webp ruler.webp backpack.webp scissors.webp
    LICENSE-fluent-emoji.txt  OFL-plus-jakarta-sans.txt
server/internal/store/
  public.go            MOD  Filter, Sort, category counts, PublicFeatured
  public_test.go       MOD
.github/workflows/ci.yml  MOD  add a node --test step
```

---

### Task 1: Assets and `/assets/` route

**Files:**
- Create: `server/internal/api/web/` (font, icons, licences, an empty `site.css` placeholder so the embed compiles)
- Create: `server/internal/api/assets.go`, `server/internal/api/assets_test.go`
- Modify: `server/internal/api/server.go` (add the route just above `GET /media/{path...}`)

**Interfaces:**
- Produces:
  - `func assetURL(name string) string` returns `"/assets/" + name + "?v=" + assetVersion(content)`. **For `app.mjs` the version covers `app.mjs` + `cart.mjs` bytes together**, because `app.mjs` imports `./cart.mjs` unversioned, and a change to `cart.mjs` alone must still bust the cache. An unknown name returns `"/assets/" + name` (Task 3's test catches missing files).
  - `func assetVersion(parts ...[]byte) string` returns the first 8 hex chars of sha256 over the concatenated parts.
  - `func (a *app) getAsset(w http.ResponseWriter, r *http.Request)` serves `GET /assets/{name}`.

- [ ] **Step 1: Fetch and prepare the files** (scratch dir first, then copy into `web/`)
  - **Font:** `https://registry.npmjs.org/@fontsource-variable/plus-jakarta-sans/latest` gives the tarball URL. Copy `package/files/plus-jakarta-sans-latin-wght-normal.woff2` to `web/jakarta.woff2` (about 27 KB). Copy `package/LICENSE` to `web/OFL-plus-jakarta-sans.txt`.
  - **Icons:** download `https://raw.githubusercontent.com/microsoft/fluentui-emoji/main/assets/<Name>/3D/<name>_3d.png` for these:

    | Name (URL-encode spaces) | File |
    |---|---|
    | Pencil | `pencil.webp` |
    | Notebook | `notebook.webp` |
    | Books | `books.webp` |
    | Paperclip | `paperclip.webp` |
    | Wrapped gift | `gift.webp` |
    | Artist palette | `palette.webp` |
    | Memo | `memo.webp` |
    | Pen | `pen.webp` |
    | Label | `label.webp` |
    | Open book | `open-book.webp` |
    | Crayon | `crayon.webp` |
    | Triangular ruler | `ruler.webp` |
    | Backpack | `backpack.webp` |
    | Scissors | `scissors.webp` |

    Convert each with PIL: resize to 128×128 (LANCZOS), save WebP quality 82 with alpha kept.
  - **Icon licence:** download `https://raw.githubusercontent.com/microsoft/fluentui-emoji/main/LICENSE` to `web/LICENSE-fluent-emoji.txt`.

- [ ] **Step 2: Write the failing tests** in `assets_test.go`

```go
func TestAssets_ServedImmutable(t *testing.T)   // GET assetURL("jakarta.woff2") → 200, Content-Type "font/woff2",
                                               // Cache-Control "public, max-age=31536000, immutable"; same for "pencil.webp" → "image/webp"
func TestAssets_UnknownIs404JSON(t *testing.T)  // "/assets/nope.js", "/assets/cart.test.mjs", "/assets/" , "/assets/..%2fpublic.go" → 404 JSON {"error":{"code":"not_found"...}}
func TestAssets_URLVersioned(t *testing.T)      // assetURL("jakarta.woff2") matches ^/assets/jakarta\.woff2\?v=[0-9a-f]{8}$;
                                               // assetVersion(a, b) != assetVersion(a, b2) and != assetVersion(a2, b)
func TestAssets_Budgets(t *testing.T)           // jakarta.woff2 ≤ 60*1024; every *.webp ≤ 12*1024;
                                               // len(app.mjs)+len(cart.mjs) ≤ 15*1024 (skip the script check while either file is absent)
```

- [ ] **Step 3: Run them.** Run `cd server && go test ./internal/api -run TestAssets`. Expected: FAIL (undefined `assetURL` / 404).

- [ ] **Step 4: Implement `assets.go`.**
  - `//go:embed web` into an `embed.FS`.
  - Serve only names found directly in `web/`, excluding `*.test.mjs`. Reject names containing `/` or starting with `.`.
  - Use an explicit content-type map: `.css` text/css; charset=utf-8, `.mjs` text/javascript; charset=utf-8, `.woff2` font/woff2, `.webp` image/webp, `.txt` text/plain; charset=utf-8.
  - Compute hashes once at init.
  - Unknown name → `writeError(w, 404, "not_found", "Not found.", nil)`.
  - Add the route `mux.HandleFunc("GET /assets/{name}", a.publicLimit(a.getAsset))`.

- [ ] **Step 5: Run.** Run `cd server && go vet ./... && go test -race ./...`. Expected: PASS.

- [ ] **Step 6: Commit.** `git add server/internal/api/web server/internal/api/assets.go server/internal/api/assets_test.go server/internal/api/server.go && git commit -m "Public site: embedded assets (font, 3D icons) served under /assets with immutable caching"`

---

### Task 2: Store: filters, price sort, category counts, featured row

**Files:**
- Modify: `server/internal/store/public.go`, `server/internal/store/public_test.go`

**Interfaces:**
- Produces:
  - `PublicQuery` gains `Filter string` (`"" | "offer" | "u10" | "10to50" | "o50"`; anything else = no filter) and `Sort string` (`"" | "price_asc" | "price_desc"`; anything else = default).
  - `PublicCategory` gains `Count int` (visible products in it).
  - `PublicPage` gains `Total int`: visible products in the current category scope (`CategoryID` or all), ignoring Search, Filter and page. It's used for "All (n)".
  - `func (s *Store) PublicFeatured(ctx context.Context, limit int) ([]PublicProduct, error)` returns visible `is_featured` products, default order, at most `limit`.

Filter SQL:
- `offer`: `p.mrp_paise IS NOT NULL AND p.mrp_paise > p.price_paise`
- `u10`: `p.price_paise > 0 AND p.price_paise < 1000`
- `10to50`: `p.price_paise BETWEEN 1000 AND 5000`
- `o50`: `p.price_paise > 5000`

Sort SQL:
- `price_asc`: `ORDER BY (p.price_paise = 0), p.price_paise, p.name_en, p.id`
- `price_desc`: `ORDER BY (p.price_paise = 0), p.price_paise DESC, p.name_en, p.id`
- default: unchanged.

Counts: one `SELECT category_id, count(*) … GROUP BY category_id` over visible products in visible categories.

- [ ] **Step 1: Write the failing tests** (reuse `pubCat`, `mustProd`, `pubIDs`, `eqIDs`)

```go
func TestPublicCatalog_Filters(t *testing.T)       // prices 5,10,50,51 rupees (+ one 0) and one with MRP>price:
                                                  // offer→only the MRP one; u10→5; 10to50→10,50; o50→51; "bogus"→all 5
func TestPublicCatalog_PriceSort(t *testing.T)     // price_asc → 5,10,50,51 then the ₹0 one; price_desc → 51,50,10,5 then ₹0;
                                                  // equal prices tie-break by name_en then id
func TestPublicCatalog_ZeroPriceFiltersAndSort(t *testing.T) // ₹0 product absent from u10/10to50/o50, last in both sorts
func TestPublicCatalog_FilterWithSearchAndPaging(t *testing.T) // 61 matching u10 products → page 1 has 60 + HasMore, page 2 has 1
func TestPublicCatalog_CountsAndTotal(t *testing.T) // hidden/deleted products and hidden categories not counted;
                                                  // Total ignores Search/Filter, respects CategoryID
func TestPublicFeatured(t *testing.T)              // only visible featured, limit respected, photo shas filled like PublicCatalog
```

- [ ] **Step 2: Run them.** Run `cd server && go test ./internal/store -run 'TestPublicCatalog|TestPublicFeatured'`. Expected: FAIL (unknown fields).

- [ ] **Step 3: Implement** in `store/public.go`. Share the product SELECT/scan between `PublicCatalog` and `PublicFeatured` (one helper), so the one-photo-per-product join stays identical.

- [ ] **Step 4: Run.** Run `cd server && go test -race ./internal/store`. Expected: PASS, including the existing 9 public tests.

- [ ] **Step 5: Commit.** `git commit -m "Store: public filters, price sort, category counts and featured row"`

---

### Task 3: Page: view model and blue template (works without JavaScript)

**Files:**
- Modify: `server/internal/api/public.go`, `server/internal/api/public_test.go`
- Rewrite: `server/internal/api/publicpage.html`
- Fill: `server/internal/api/web/site.css`

**Interfaces:**
- Consumes: Task 1 `assetURL` (registered as template func `asset`); Task 2 `Filter`, `Sort`, `Count`, `Total`, `PublicFeatured`.
- Produces (Task 5 relies on these exact hooks):
  - `<body data-wa="<digits or empty>" data-shop="<ShopName>" data-lang="en|hi">`.
  - `<script type="application/json" id="i18n">`: the cart/orders/profile labels below as a JSON object (keys = the `js` names in the table), produced with `html/template`'s JSON escaping.
  - Every orderable card/row: `class="card"` or `class="row"` with `data-id`, `data-name` (display name in the page language), `data-price` (paise), `data-unit` (per-label like "per sheet", "" for PIECE), `data-thumb` (sha or ""), containing `<a class="ask" …>` (the no-JS link) and `<span class="cartslot"></span>` (where the script puts the button).
  - Orderable = `price_paise > 0` **and** WhatsApp is set. Non-orderable cards get no `cartslot` and no `data-price`.
  - Script-only elements carry the attribute `hidden` and class `js-only`; the script removes `hidden`.
  - Sheet containers: `<div id="sheet-cart">`, `<div id="sheet-orders">`, `<div id="sheet-profile">`, all empty and `hidden`. The categories sheet `<div id="cats">` is server-rendered, opened by `href="#cats"` and shown via CSS `:target`.
  - Bottom nav items: Home `/`, Categories `#cats`, Offers `?f=offer`, Orders `#orders` (js-only), Profile `#profile` (js-only).
  - Cart badge `<span class="count" id="cart-count">` in the header; the cart bar is `<a id="cartbar" href="#cart" hidden>`.
  - `<script type="module" src="{{asset "app.mjs"}}">` at the end of body.
  - The banner carousel is `<div class="slides">` containing `<section class="slide">`s.
- Helpers in `public.go`:
  - `type pubParams struct{ Cat, Q, F, Sort string; Page int; Hindi bool }` and `func (p pubParams) href() string`. This replaces `pubHref` and keeps today's parameter order, with `f` and `sort` added. `href()` with only `Page`/`Hindi` defaults is `"/"`.
  - `func categoryIcon(nameEN string) string` returns an icon base name. It checks the lower-cased words of `nameEN`; a word matches when it **starts with** a keyword. Rules, first match wins:
    - `pen`, `pencil` → `pencil`
    - `notebook`, `register`, `copy` → `notebook`
    - `book` → `books`
    - `office`, `school`, `stapler`, `glue` → `paperclip`
    - `gift` → `gift`
    - `art`, `craft`, `colour`, `color`, `paint` → `palette`
    - otherwise → `memo`
  - `func unitPer(unit string, hindi bool) string`: `SHEET`→"per sheet"/"प्रति शीट", `METRE`→"per metre"/"प्रति मीटर", `PACK`→"per pack"/"प्रति पैक", `DOZEN`→"per dozen"/"प्रति दर्जन", `KG`→"per kg"/"प्रति किलो", else "".
  - `func offPercent(price int64, mrp *int64) int`: `floor((mrp-price)*100/mrp)` when `mrp > price > 0`, else 0.
- Rules:
  - **Home** = no `c`, `q`, `f`, `sort` and page 1. Only Home shows the slides, tiles, Trending (`PublicFeatured(ctx, 12)`; the section is hidden when empty) and the strip.
  - Category page, search and any filter or sort show the hero (category name + `Count` + icon; for search, "Results for …") plus chips and sort.
  - Chip "All" shows `(Total)` only on category or "all" pages without `q`.
  - `NoIndex` additionally when `f` or `sort` is set.
  - Unknown `f`/`sort` values render like none.
  - Sort is a `<form method="get">` with a `<select name="sort">` and a submit button labelled Sort (hidden when the script runs, since `app.mjs` submits on change). Hidden inputs keep `c`, `q`, `f`, `lang`.
  - Product image: medium photo, else `{{asset (print icon ".webp")}}` of the card's category icon at 56 %.
  - Slide buttons: slides 1 and 3 link to `#all` (the id of the "All products" section). Slide 2 and the strip link to `wa.me` with `BookListMsg`.

**Labels** (add to `pubLabels`, use keyed literals; the `js` column = key in the i18n JSON):

| field / js | English | Hindi |
|---|---|---|
| Tagline | Stationery · Books · Office · Gifts | स्टेशनरी · किताबें · ऑफ़िस · गिफ़्ट |
| Search (existing, new text) | Search for pens, notebooks, gifts… | पेन, कॉपी, गिफ़्ट खोजें… |
| S1Title / S1Sub / S1Btn | Stationery, Books & Gifts / All in one place, at the best prices / Shop now | स्टेशनरी, किताबें और गिफ़्ट / सब एक जगह, सही दाम पर / देखें |
| S2Title / S2Sub / S2Btn | Got a school book list? / Send a photo, we'll pack the whole list / Send on WhatsApp | स्कूल की किताबों की लिस्ट है? / फ़ोटो भेजें, पूरी लिस्ट हम तैयार करेंगे / WhatsApp पर भेजें |
| S3Title / S3Sub / S3Btn | We deliver nearby / Add to cart and order on WhatsApp / Start shopping | आस-पास डिलीवरी / कार्ट में डालें, WhatsApp पर ऑर्डर करें / ख़रीदारी शुरू करें |
| Trending / SeeAll / AllProducts | Trending this week / See all / All products | इस हफ़्ते के ख़ास / सभी देखें / सारा सामान |
| StripText | Send a photo on WhatsApp and we'll pack the whole list for you. | WhatsApp पर फ़ोटो भेजें, हम पूरी लिस्ट पैक कर देंगे। |
| BookListMsg | Hi, here is my school book list: | नमस्ते, यह मेरी स्कूल की किताबों की लिस्ट है: |
| NavHome / NavCats / NavOffers / NavOrders / NavProfile | Home / Categories / Offers / Orders / Profile | होम / श्रेणियाँ / ऑफ़र / ऑर्डर / प्रोफ़ाइल |
| OnOffer / U10 / R10to50 / O50 | On offer / Under ₹10 / ₹10 – ₹50 / Above ₹50 | ऑफ़र पर / ₹10 से कम / ₹10 – ₹50 / ₹50 से ऊपर |
| Sort / SortRec / SortAsc / SortDesc | Sort / Recommended / Price: low to high / Price: high to low | क्रम / सुझाए गए / दाम: कम से ज़्यादा / दाम: ज़्यादा से कम |
| Items (fmt) / Off (fmt) / ResultsFor | %d items / %d%% OFF / Results for | %d सामान / %d%% छूट / खोज: |
| js cart, viewCart, items, total | Your cart / View cart / Items / Total | आपका कार्ट / कार्ट देखें / सामान / कुल |
| js pickup, delivery, address, name | Pickup / Delivery / Delivery address / Your name (optional) | दुकान से लें / डिलीवरी / डिलीवरी का पता / आपका नाम (ज़रूरी नहीं) |
| js noPay, deliveryNote, preview, send, empty, add | No online payment. We'll confirm on WhatsApp and keep it ready. / Delivery charge, if any, confirmed on WhatsApp. / The message we receive / Send order on WhatsApp / Your cart is empty / Add to cart | ऑनलाइन पेमेंट नहीं। हम WhatsApp पर पक्का करके सामान तैयार रखेंगे। / डिलीवरी चार्ज, अगर हो, WhatsApp पर बताएँगे। / हमें यह संदेश मिलेगा / WhatsApp पर ऑर्डर भेजें / आपका कार्ट ख़ाली है / कार्ट में डालें |
| js orders, opened, again, noOrders, ordersHint | My orders / Opened in WhatsApp / Order again / No orders yet / Orders sent from this phone. | मेरे ऑर्डर / WhatsApp में खोला गया / फिर से ऑर्डर करें / अभी कोई ऑर्डर नहीं / इस फ़ोन से भेजे गए ऑर्डर। |
| js profile, yourName, saved, language, shop, call, directions | Profile / Your name / Saved only on this phone. / Language / The shop / Call / Directions | प्रोफ़ाइल / आपका नाम / सिर्फ़ इसी फ़ोन में सेव होता है। / भाषा / दुकान / कॉल करें / रास्ता |

Also put the shop's WhatsApp number, maps URL and the language-switch href in the i18n JSON as `wa`, `maps` and `switchHref`. Profile needs them.

- [ ] **Step 1: Write the failing tests** in `public_test.go` (use `pubGet`, `pubCategory`, `pubProduct`, `html.UnescapeString` where needed)

```go
func TestPublic_HomeSections(t *testing.T)        // "/" has class="slides", 3 class="slide", tiles (one per visible category + All + Offers),
                                                 // Trending only when a featured product exists; "/?c=<id>" has none of slides/strip/Trending
func TestPublic_FilterAndSortParams(t *testing.T) // "/?f=u10&sort=price_asc" → only <₹10 items in ascending order, has noindex, no canonical;
                                                 // chip links keep c/q/lang; "/?f=junk" is Home (junk f ignored): it has class="slides"
func TestPublic_CardDataAttributes(t *testing.T)  // data-id, data-name, data-price="7000", data-unit="per sheet" for a SHEET product, data-thumb;
                                                 // cartslot present; ask link present (no-JS fallback)
func TestPublic_ZeroPriceNoCart(t *testing.T)     // price 0 → "Ask for price", ask link, no data-price, no cartslot
func TestPublic_NoWhatsAppHidesOrdering(t *testing.T) // ShopWhatsApp "" → body data-wa="", no cartslot, no class="ask", no "wa.me",
                                                 // only slide 1, no strip, no #orders link
func TestPublic_OffBadge(t *testing.T)            // price 70, MRP 75 → "6% OFF"; Hindi page → "6% छूट"; MRP ≤ price → no badge
func TestPublic_AssetsResolve(t *testing.T)       // every /assets/… URL in "/" (incl. icons and the module script) GETs 200
func TestPublic_I18nJSON(t *testing.T)            // the #i18n script parses as JSON with keys cart,send,pickup,delivery,wa,maps,switchHref;
                                                 // Hindi page has "आपका कार्ट"
func TestCategoryIcon(t *testing.T)               // "Pens and Pencils"→pencil, "Notebooks and Registers"→notebook, "Books"→books,
                                                 // "Office and School Supplies"→paperclip, "Gifts"→gift, "Art & Craft"→palette,
                                                 // "Chart Paper"→memo (word-prefix, not substring), "Open shelf"→memo
func TestUnitPerAndOffPercent(t *testing.T)       // table cases incl. mrp nil, mrp == price, price 0
```

Change `TestPublic_EscapesNames`: assert the escaped `&lt;script&gt;alert(1)&lt;/script&gt;` is present and `<script>alert(1)` is absent. The page now legitimately contains `<script` tags.

- [ ] **Step 2: Run them.** Run `cd server && go test ./internal/api -run 'TestPublic|TestCategoryIcon|TestUnitPer'`. Expected: the new tests FAIL.

- [ ] **Step 3: Implement** `public.go` view model and helpers, the template, and `site.css`.
  - Layout and look follow the mockup file. The phone layout is in the mockup's left frame; the ≥ 900 px layout follows its tablet frame: rail, hero, chips, 4–5 column grid, header icons instead of the bottom nav.
  - Use `@font-face { font-family: "Plus Jakarta Sans"; src: url(<asset jakarta.woff2>) format("woff2"); font-weight: 500 800; font-display: swap }`.
    - CSS can't call the template func, so put this one rule in a small inline `<style>` in the template `<head>`; everything else lives in `site.css`.
  - Link `site.css` via `{{asset "site.css"}}`.
  - The carousel uses CSS scroll-snap (`overflow-x:auto; scroll-snap-type:x mandatory`) and works without JS.

- [ ] **Step 4: Run.** Run `cd server && go vet ./... && go test -race ./...`. Expected: PASS, including every pre-existing public test. `TestPublic_HidesPrivate` stays unchanged.

- [ ] **Step 5: Commit.** `git commit -m "Public page: blue layout with banners, category tiles, trending, filters and price sort"`

---

### Task 4: `cart.mjs`, the pure cart and message logic, with node tests

**Files:**
- Create: `server/internal/api/web/cart.mjs`, `server/internal/api/web/cart.test.mjs`
- Modify: `.github/workflows/ci.yml` (add a step to the `server` job after `go test`: `- run: node --test internal/api/web/`. Node is preinstalled on `ubuntu-latest`; the job's working directory is `server`.)

**Interfaces** (all named exports, no DOM, no globals):
- `MAX_QTY = 99`; `MAX_ORDERS = 20`; `ADDRESS_MAX = 200`; `NAME_MAX = 60`
- `rupees(paise: number): string` returns `"₹70"` or `"₹12.50"`, the same as Go's `rupees`.
- `parseList(json: string|null): Array`: valid arrays only, else `[]`. Cart entries must have string `id` and `name`, integer `pricePaise > 0` and integer `qty` 1–99; invalid entries are dropped.
- `parseProfile(json: string|null): {name: string, address: string}`: anything invalid becomes `{name:"", address:""}`.
- `setQty(cart, item: {id,name,pricePaise,unit,thumb}, qty: number): Array` returns a new array. `qty` is clamped to 0–99; 0 removes the line; a new item is appended at the end.
- `qtyOf(cart, id): number`
- `refresh(cart, items: Array<{id,name,pricePaise,unit,thumb}>): Array`: matching ids take the new name, price, unit and thumb; others are untouched.
- `totals(cart): {count: number, paise: number}`
- `canSend(cart, mode: "pickup"|"delivery", address: string): boolean`: the cart is non-empty, and delivery needs a non-blank address.
- `orderText(cart, {shop, lang: "en"|"hi", mode, address, name}): string`. Exact copy:
  - English:
    ```
    Hi <shop>, I'd like to order:
    • <qty> × <name>[ (<unit>)] — <rupees(line)>
    Total: <rupees(total)>
    🛵 Delivery to: <address>          (pickup: 🏪 I'll pick it up from the shop)
    — <name>                           (omitted when name is blank)
    ```
  - Hindi: `नमस्ते <shop>, मुझे यह ऑर्डर करना है:`, the same item lines, `कुल: <rupees>`, `🛵 डिलीवरी का पता: <address>`, pickup `🏪 दुकान से ले जाएँगे`, `— <name>`.
  - The address and name are trimmed, internal newlines and whitespace runs collapse to `", "`/single spaces, and they're cut to `ADDRESS_MAX`/`NAME_MAX` characters.
  - Lines are joined with `\n`.
- `waHref(number: string, text: string): string` returns `"https://wa.me/" + number + "?text=" + encodeURIComponent(text)`.
- `pushOrder(orders, order): Array`: the new order goes first, and the list is cut to `MAX_ORDERS`.

- [ ] **Step 1: Write the failing tests** in `cart.test.mjs` with `node:test` and `node:assert/strict`:
  - `rupees`: 7000→"₹70", 1250→"₹12.50", 5→"₹0.05".
  - `setQty`: add, increment to 100 clamps to 99, 0 removes, the input array is not mutated.
  - `parseList`: `null`, `"{"`, `"{}"`, `'[{"id":1}]'`, a valid entry plus an invalid one (keeps 1).
  - `parseProfile`: `"[1]"`, `null`, valid.
  - `refresh`: the price changes for a matching id; a non-matching item is kept as is.
  - `totals`: 2×9000 + 3×1000 → `{count:5, paise:21000}`.
  - `canSend`: empty cart false; pickup with blank address true; delivery with `"   \n "` false; delivery with an address true.
  - `orderText`: exact full-string equality for:
    1. The spec example, English delivery: Long Register ×2 ₹90; Chart Paper ×3 ₹10 unit "per sheet"; address "House 12, Lane 3, near Army Public School"; name "Rahul". Expected:
       ```
       "Hi Pooja Book Dipo, I'd like to order:\n• 2 × Long Register 200 Pages — ₹180\n• 3 × Chart Paper (per sheet) — ₹30\nTotal: ₹210\n🛵 Delivery to: House 12, Lane 3, near Army Public School\n— Rahul"
       ```
    2. Pickup with a blank name: no `—` line.
    3. Hindi pickup.
    4. An address with newlines `"House 12\nLane 3"` becomes `"House 12, Lane 3"`.
    5. A 300-character address is cut to 200.
  - `waHref`: Devanagari and `&` are encoded.
  - `pushOrder`: 21 pushes keep 20, newest first.

- [ ] **Step 2: Run them.** Run `node --test server/internal/api/web/`. Expected: FAIL (module not found).

- [ ] **Step 3: Implement `cart.mjs`.**

- [ ] **Step 4: Run.** Run `node --test server/internal/api/web/` and `cd server && go test ./internal/api -run TestAssets_Budgets`. Expected: PASS, and `cart.test.mjs` is still not served (404 test from Task 1).

- [ ] **Step 5: Commit.** `git commit -m "Public site: pure cart and WhatsApp order message logic with node tests, run in CI"`

---

### Task 5: `app.mjs`: cart, Orders, Profile and carousel on the page

**Files:**
- Create: `server/internal/api/web/app.mjs`
- Modify: `server/internal/api/web/site.css` (sheet, stepper, cart bar styles if not already there), `server/internal/api/public_test.go` (preview helper)

**Interfaces:**
- Consumes:
  - Task 3's DOM hooks, exactly as listed there.
  - Task 4's exports, loaded with a dynamic `import("./cart.mjs?v=" + new URL(import.meta.url).searchParams.get("v"))` at start-up. `cart.mjs` is cached as immutable, and Task 1 makes `app.mjs`'s version cover both files, so every deploy that changes either file fetches a matching pair.
- Storage keys: `pbd.cart.v1`, `pbd.orders.v1`, `pbd.profile.v1`, `pbd.mode.v1` (`"pickup"|"delivery"`).

Behaviour (no new exports; this file is glue):
1. **Start-up.** With `body[data-wa]` empty, do nothing except the carousel.
2. **Reveal and wire cards.**
   - Un-hide `.js-only`.
   - In each orderable card, hide `.ask` and render the cart button in `.cartslot`: an outlined cart icon with `aria-label` = i18n `add`, or the `− qty +` stepper.
   - `refresh` the cart from the cards on the page, then save.
3. **Keep counts live.** Every change updates the header `#cart-count`, the `#cartbar` (hidden when empty; text "`<count> items · <₹total>`" plus i18n `viewCart`) and every rendered stepper.
4. **Open sheets by hash.** `#cart`, `#orders` and `#profile` open the matching `#sheet-*` (rendered from storage on open). Closing (× or the backdrop) uses `history.back()` when the hash was pushed by us, else it clears the hash. The Back button therefore closes sheets.
5. **Cart sheet.**
   - Lines with steppers, then the bill.
   - The Pickup | Delivery toggle, saved to `pbd.mode.v1`. The address textarea (delivery only) is prefilled from the profile and saved back to it on input. The name input shows only when the profile name is blank.
   - Notes from i18n, a live `orderText` preview, and the Send `<a>`. Its `href` = `waHref(data-wa, orderText(...))` when `canSend`; otherwise it has no `href` plus `aria-disabled="true"`.
   - Clicking Send (when allowed) runs `pushOrder` with `{at: Date.now(), lines, totalPaise, mode, address}`, empties the cart, then lets the link navigate.
6. **Orders sheet.**
   - The list is newest first: date (`toLocaleDateString(lang === "hi" ? "hi-IN" : "en-IN")`), total, items and i18n `opened`.
   - Order again adds each line via `setQty` (existing qty + line qty, clamped), then opens `#cart`.
   - The empty state uses `noOrders`.
7. **Profile sheet.**
   - Name and address inputs, saved on input. The `saved` note.
   - A language link (`switchHref`).
   - Shop buttons: Call `tel:+<wa>`, WhatsApp `waHref(wa, "")` and Directions (`maps`, hidden when empty).
8. **Carousel.** It auto-advances every 5 s by scrolling `.slides` to the next `.slide`. It pauses for 10 s after any touch or scroll by the user. Don't auto-advance when `matchMedia("(prefers-reduced-motion: reduce)")` matches or when there's only one slide.
9. **Sort select.** On change, submit its form; hide its submit button.

- [ ] **Step 1: Add a preview helper** to `public_test.go`: `TestPublic_Preview`.
  - It is skipped unless `PREVIEW_ADDR` is set.
  - It seeds 3 categories (names from the live shop: "Pens and Pencils", "Notebooks and Registers", "Office and School Supplies"), about 12 products (2 with MRP > price, 1 PRICE_LIST category with SHEET units, 2 featured, 1 ₹0) and `SHOP_WHATSAPP=918318992679`.
  - It serves the API handler on `PREVIEW_ADDR` and blocks until killed.
  - This is how the controller screenshots the page; it is not a CI test.
- [ ] **Step 2: Implement `app.mjs`** and any CSS it needs.
- [ ] **Step 3: Check budgets and tests.** Run `cd server && go vet ./... && go test -race ./...` and `node --test internal/api/web/`. Expected: PASS (`TestAssets_Budgets` now also checks the 15 KB script budget).
- [ ] **Step 4: Check it in a real browser** (headless Chrome).
  1. Run `PREVIEW_ADDR=127.0.0.1:8099 go test ./internal/api -run TestPublic_Preview -timeout 0` in the background.
  2. Screenshot `/` at 380×800 and 1280×800, plus `/?c=<first id>&sort=price_asc` at 380.
  3. Use the Chrome DevTools Protocol, or `--remote-debugging-port` plus a small node script with no new dependencies, to:
     - Click the cart button on two cards.
     - Open `#cart`, toggle Delivery and type an address.
     - Assert the Send `href` starts with `https://wa.me/918318992679?text=Hi%20Pooja%20Book%20Dipo`.
     - Reload, and assert the cart count survived.
  4. Save the screenshots to the scratchpad and report their paths.
  - *If CDP scripting turns out heavier than ~60 lines, do steps 1–2 only and report that the click-through was checked by hand.*
- [ ] **Step 5: Commit.** `git commit -m "Public site: cart, pickup or delivery, Orders and Profile on the phone, banner carousel"`

---

### Task 6: Ship (controller; needs the owner)

- [ ] **Step 1:** Run the whole-branch review (subagent-driven-development final review). Do one fix wave if needed.
- [ ] **Step 2:** Push the branch to `verify/blue-web-1`. Wait for **CI** (server job incl. `node --test`) to pass. The Android workflow also runs on that push; this plan changes no Android files, so its result is informational.
- [ ] **Step 3:** **Ask the owner:** "Push main to deploy the new website?" Only on yes: fast-forward `main`, push with the shaurya-8055 credential helper, and watch "Deploy server" until it succeeds.
- [ ] **Step 4:** Verify live on `https://poojabookdipo.armymedicinesupplier.in`:
  - `/healthz` returns ok.
  - `/` has `class="slides"`.
  - `/assets/jakarta.woff2?v=…` returns 200 `font/woff2` immutable.
  - `/?f=offer` lists the Geometry Box and the Stapler.
  - `/nope` returns the JSON 404.
  - `/app` returns 200.
  - `echs-api` and `echs-caddy` are active.
  - Take a 380 px screenshot of the live page and show it to the owner.
