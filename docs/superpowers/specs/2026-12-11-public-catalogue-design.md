# Public catalogue page (phase 1.5)

## Why

Customers at home want to check whether Pooja Book Dipo has something before they come in, and then
message the shop. Today they can't: the catalogue is visible only on the shop tablet and in the
family's app. The page's one job is to answer "do they have it, and how much?" and turn that into a
WhatsApp message.

## Goals

- Anyone with the link sees every **visible** category and product, with price and photo, on their phone.
- Search for one item is the main path; category tabs are the second.
- Every product has **Ask on WhatsApp**, opening a chat with the shop pre-filled with that product.
- A general **Message us** button for things not listed, and a **Directions** link to the shop.
- Fast on cheap phones and patchy data; findable on Google.
- Still ₹0/month: served by the existing Go server on the Oracle VM.

## Non-goals

Cart, ordering, payment, customer accounts, opening hours (none given yet; one line to add later),
per-category price hiding, analytics, an admin screen for the page (it mirrors the app's data).

## Anti-goals (failure even if it "works")

- Showing anything private: hidden products or categories, deleted items, staff names (`updated_by`),
  stock numbers, barcodes, price history.
- Breaking the app: existing API routes, auth, the `/app` download page and the 404 for unknown paths
  stay as they are.
- A heavy page: no JS framework, no web fonts, no full-size photos in lists.

## Decisions (from the conversation)

- **Audience:** customers at home, then message the shop.
- **Prices shown**, with MRP struck through beside the price when MRP is higher (as on the tablet).
- **Shop:** name "Pooja Book Dipo"; WhatsApp 8318992679 (`https://wa.me/918318992679`);
  Directions link `https://share.google/gvgFlveWhrnH7J1Cg`.
- **Approach A:** pages rendered by the Go server with `html/template`, like `/app`.
- **QR code on the tablet** pointing to the page (from the original design, section 19).

## Approaches considered

- **A. Server-rendered pages (picked).** HTML from Go; search and tabs are plain links
  (`/?q=stapler`, `/?c=<category id>`). Light on cheap phones, indexable by Google, no new moving parts.
  Each search is a page load.
- **B. One page + public JSON feed + client-side filtering.** Instant search after load, but downloads
  the whole catalogue up front, needs JS, and is invisible to search engines.
- **C. Static files regenerated on every change.** Fastest serving, but a regeneration job that can go
  stale or fail silently: too much machinery for one shop.

## Design

### Route and parameters

- `GET /{$}` (the site root only; every other unknown path still gets the JSON 404).
- `q` = search text, `c` = category id, `lang=hi` = Hindi, `page` = 1-based page number.
- Public: no auth. **Its own rate limiter** (a separate instance of the existing limiter, 120 requests
  per minute with a burst of 30 per IP), *not* the shared `ipLimit` (20/min) that guards sign-in and
  pairing. Every search and tab tap is a page load, Indian mobile carriers share IPs, and the shop wifi
  shares an IP with the owner's phone, so the public page must neither 429 normal browsing nor lock the
  owner out of sign-in. *(builder's call, from the review)*
- `Cache-Control: public, max-age=60`. Only Caddy sits in front of the server (reverse proxy on the
  same VM, no CDN), so this helps browsers and WhatsApp's link preview; `clientIP` already trusts
  X-Forwarded-For from loopback.

### Data (new store read, one query per page)

- Categories: `deleted = 0 AND is_hidden = 0`, ordered by `sort_order, name_en`.
- Products: `deleted = 0 AND is_hidden = 0` and their category is visible; with `c`, only that
  category. Order: featured first, then category `sort_order`, then `name_en`.
- First photo per product: lowest `position` with `deleted = 0`; only `sha_thumb` and `sha_medium` are
  read.
- Columns read for products: id, category_id, name_en, name_hi, price_paise, unit, pack_size, mrp_paise,
  is_featured. Nothing else leaves the database.
- Search (`q`): split into words; every word must appear (case-insensitive `LIKE`) in `name_en`,
  `name_hi` or `search_aliases`. A few hundred rows make this instant, so no full-text index.
  `ponytail:` LIKE scan; add FTS if the catalogue passes ~10k products.
- Paging: 60 products per page, with a "More" link to `page+1`.

### Page

```
 Pooja Book Dipo                [Message us]
 [ Search products…           ] [Search]   हिंदी
 All | Pens and Pencils | Notebooks | Office …
 ┌──────────────────────────────────────────┐
 │ [img] Kangaro Stapler No 10        ₹70   │
 │       MRP ₹75        [Ask on WhatsApp]   │
 │ [img] A4 Paper Sheet          ₹1 / sheet │
 │                      [Ask on WhatsApp]   │
 └──────────────────────────────────────────┘
 [More]
 Pooja Book Dipo · Directions · WhatsApp 8318992679
```

- TILES categories show the medium photo large; PRICE_LIST categories show compact rows with a small
  thumbnail if one exists. In "All" and in search results, use each product's own category style.
- Images: `/media/<sha>.webp`, `loading="lazy"`, fixed width/height so the page doesn't jump.
- Price: `₹70`, paise only when not zero (`₹12.50`); unit suffix for non-PIECE (`/ sheet`, `/ metre`,
  `/ dozen`, `/ pack`, `/ kg`); pack size shown when set; MRP struck when higher than the price.
- **Ask on WhatsApp:** `https://wa.me/918318992679?text=` + URL-encoded
  `Hi, do you have <name> (₹<price>)?` (Hindi page: Hindi sentence, Hindi name when set).
- **Message us:** same number, text `Hi, I'm looking for `.
- Empty search: "Nothing found for '<q>'. Ask us on WhatsApp", with the Message us button pre-filled
  with the search text.
- Hindi: `lang=hi` switches the UI strings and uses `name_hi` where set, `name_en` otherwise. Links on
  the page keep `lang`.
- `<title>` and meta description name the shop and, on category pages, the category; plain HTML, a
  little CSS inline, no JS.
- Google: the root and category pages are indexable with a `<link rel="canonical">`; search results
  (`q`) and pages after the first carry `<meta name="robots" content="noindex">`. Add
  `GET /robots.txt` allowing everything (it would otherwise hit the JSON 404). No sitemap yet.
  *(builder's call, from the review)*
- A product with price 0 shows "Ask for price" instead of ₹0, and its WhatsApp text leaves the price
  out. Photos are listed from the database only; a missing file on disk is not checked (uploads are
  verified before a photo row exists). *(builder's call, from the review)*

### Settings

Shop name, WhatsApp number and Directions URL come from the server's env file (`SHOP_NAME`,
`SHOP_WHATSAPP`, `SHOP_MAPS_URL`) through `internal/config`, so they change without a code change. If
`SHOP_WHATSAPP` is empty the WhatsApp buttons are left out (the page still lists products). Setting
these on the VM is a VM change: ask Shaurya first. All three are optional and the server must start
without them: `SHOP_NAME` defaults to "Pooja Book Dipo"; an empty `SHOP_MAPS_URL` hides Directions.
*(builder's call, from the review)*

### Tablet QR code

The display screen shows a small "Browse from home" QR code of the page URL
(`BuildConfig.SERVER_URL`, which the app already has), drawn with the ZXing core the app already has. Placement is
the builder's call; it must not cover products or steal taps. Only on the display, not owner screens.

### Tests (server)

- Hidden product, hidden category, deleted product and deleted photo never appear in the HTML.
- No `updated_by` name, stock or barcode appears in the HTML.
- No auth needed (200 without a token); unknown paths still return the JSON 404; `/app` unchanged.
- Search: multi-word AND, matches Hindi name and aliases; `c` filters; paging links.
- WhatsApp link: correct number and URL-encoded text; omitted when the number is unset.
- Template escaping: a product named `<script>` renders as text.
- Price formatting and MRP strike.

## Left to the builder

Exact CSS and colours (match the app's teal), where the QR code sits on the display screen, the Hindi
UI strings' wording, and the HTML structure, within the rules above.
