# Blue redesign: website with cart → WhatsApp, shop tablet, family app

## Why

The owner finds every screen "naive": the text, colours, layout and customer experience. Customers
should feel they're in a modern Indian shopping app (Blinkit, Zepto, Flipkart are the reference
feel). The design must be Pooja Book Dipo's own, not a copy of any of them. The owner also wants
customers at home to **build a cart and send it to the shop on WhatsApp**, with **delivery nearby** as
an option, which turns the website from browsing into ordering.

The owner approved two reference mockups (their own images, plus the clickable mockups
`docs/superpowers/specs/2026-12-12-blue-redesign-mockup.html`, which holds the agreed layout; its `/files/*.png` icons are the Fluent 3D set) and gave the palette.
They then handed the remaining decisions to the builder ("take decision, take best"). Every decision
below that the owner did not state is marked *(my call)*.

## Goals

- One blue design language shared by the **website**, the **shop tablet** and the **family app**.
- **Website:** browse, search, filter and sort; add to cart; choose pickup or delivery; send the cart as
  one WhatsApp message to 8318992679. Orders and Profile tabs work **without customer accounts**.
- **Tablet:** the same look, laid out for a 10" landscape counter screen. It gets a "Show at counter"
  list instead of a cart that sends anything.
- **Family app:** the new look and cleaner layouts on every screen. **No change to what any screen does
  or the steps it takes.**

## Non-goals

- Customer accounts, sign-in, server-side orders or order status, online payment.
- Delivery fees or minimum-order rules worked out by the site. The shop confirms them on WhatsApp.
- Sub-categories ("Pencils, Pens, Sharpeners" chips), "Popular" sort (no sales data), notifications.
- A per-category description field (the category banner shows the name and item count only).
- Opening hours (none given yet; add them when the owner gives them).
- Changes to sync, auth, the outbox, camera or any server API the app uses.

## Anti-goals (failure even if it "works")

- Any private data on the public site: hidden or deleted rows, staff names, stock, barcodes, price
  history. (Unchanged from the phase 1.5 design.)
- Anything the customer types leaving their phone except inside the WhatsApp message they send.
  No analytics, no third-party requests: fonts and icons are served by our own server.
- A heavy site. Budget: **page script ≤ 15 KB, one font file ≤ 60 KB**, icons ≤ 12 KB each, and no
  framework. *This replaces the phase 1.5 rule "no JS, no web fonts", on purpose.*
- Breaking the family's habits: same screens, same buttons in the same order, same words.
- A site that stops working without JavaScript. Browsing, search, filters and a per-product
  "Ask on WhatsApp" link must still work; the script upgrades them.

## Decisions from the conversation

- **Palette (owner's):** Royal Blue `#073DAF`, Primary Blue `#0866F5`, Sky Blue `#B9DCFF`,
  Ice White `#F5F9FF`, Gift Gold `#FFB83F`, Coral `#F47D82`. "Use blue for buttons, navigation, links,
  headers and branding. Keep backgrounds mostly white so stationery product images stand out."
- **Layout:** follows the owner's reference image (phone + tablet), as built in the mockup file.
- **Cart → WhatsApp on the website**: the whole cart goes as one message.
- **Delivery nearby: yes.** Pickup or delivery is chosen in the cart.
- **Tablet: "design it accordingly"** (the owner's words), so it gets the same look with a
  counter-appropriate cart.

## Approaches considered

**Website**
- **A. Server-rendered pages + one small script (picked, my call).** The Go server keeps rendering
  HTML. One vanilla script adds the cart, Orders, Profile and the message, all kept in `localStorage`.
  It's fast on cheap phones, still findable on Google, works without JS, and needs nothing new to host.
- B. Single-page app (React etc.) over a JSON feed. It taps through a little more smoothly, but brings
  a new toolchain, a bigger download, worse indexing and a new public API.

**App**
- **A. A design kit (theme + shared components), then rework screens with it (picked, my call).**
  The tablet screens are fully re-laid-out. The family screens get the kit and tidier layouts but keep
  their flows.
- B. Colours only. Cheap, but the layouts stay plain, which is the owner's complaint.
- C. Redesign every family screen from scratch. Weeks of work and retraining for screens only
  the family sees.

**Order (my call):** the website first (Plan 1). It deploys from the server alone and helps
customers now. The app comes second (Plan 2), before the first app release (`tools/release.sh 1 0.1.0`
is still pending).

## Design language (shared)

| Token | Value | Use |
|---|---|---|
| royal | `#073DAF` | header gradient start, headings on light banners |
| blue | `#0866F5` | buttons, links, selected states, cart button, nav |
| sky | `#B9DCFF` | header sub-text, banner gradient end, inactive dots |
| ice | `#F5F9FF` | tiles, image wells, bill box, page tint |
| gold | `#FFB83F` | banner accent shape, "book list" strip |
| coral | `#F47D82` | discount badge, cart count badge, "Hidden" tag |
| ink | `#0B1B3F` *(my call)* | body text |
| muted | `#5B6B8C` *(my call)* | secondary text |
| line | `#E3ECFA` *(my call)* | card and field borders |

- WhatsApp green `#25D366` appears **only** on the WhatsApp mark itself.
- **Font:** Plus Jakarta Sans (SIL OFL), weights 500/600/700/800. Hindi text falls back to the
  device's Devanagari font (Noto Sans Devanagari on Android; system stack on the web). *(my call)*
- **Shapes:** cards 18 px radius, image wells 13, tiles 16, buttons and chips 10–12, sheets 24 at the
  top. 1 px `line` borders with a faint blue shadow (`0 4px 14px rgba(7,61,175,.05)`).
- **Header:** 160° gradient royal → blue, white shop name (800), sky tagline
  "Stationery · Books · Office · Gifts" / "स्टेशनरी · किताबें · ऑफ़िस · गिफ़्ट".
- **Logo mark:** an open book drawn as a line icon (as in the mockup). It's a placeholder until the
  owner supplies a logo. *(my call)*
- **Illustrations:** Microsoft Fluent Emoji 3D (MIT licence; keep the licence text with the assets).
  They're used for category tiles, banners, and products without a photo. Converted to WebP at 128 px
  for the web and as app drawables. *(my call)*
- **UI icons:** simple line icons (inline SVG on the web; Material icons core in the app).
- **Category icon** comes from the English category name. The first keyword match wins, checked in
  this order:

  | Keywords in `name_en` (case-insensitive) | Icon |
  |---|---|
  | pen, pencil | pencil |
  | notebook, register, copy | notebook |
  | book | books |
  | office, school, stapler, glue | paperclip |
  | gift | wrapped gift |
  | art, craft, colour, color, paint | artist palette |
  | anything else | memo |

  The same table lives in Go and in Kotlin. *(my call: no new category field.)*

## Website

### Pages (same routes, new parameters)

Everything stays under `GET /{$}` with today's `q`, `c`, `lang`, `page`. Two parameters are new:

- `f` = filter: `offer` (MRP above price), `u10` (price < ₹10), `10to50` (₹10–₹50 inclusive),
  `o50` (> ₹50). Unknown values are ignored.
- `sort` = `price_asc` | `price_desc`. The default is today's order (featured first, then category
  order, then name).

Filters and sort run on the server, so paging stays correct. The canonical/noindex rules from phase
1.5 stay. A page with `f` or `sort` set gets `noindex` *(my call: avoids duplicate pages in Google)*.

**Phone layout (< 900 px)**, as in the mockup file:
1. Sticky header: menu, logo, name and tagline, cart icon with coral count badge. A white search box
   below.
2. **Home** (no `q`, `c` or `f`):
   - A banner carousel of 3 fixed slides, each with a 3D-icon collage, swiped with CSS scroll-snap and
     auto-advancing every 5 s with JS:
     1. "Stationery, Books & Gifts — All in one place" (Shop now → All items).
     2. "Got a school book list? Send a photo, we'll pack it" (→ WhatsApp).
     3. "We deliver nearby — order on WhatsApp" (→ cart).
   - Category tiles in a 4-column grid: All, each visible category with its icon, and Offers last
     (→ `?f=offer`). Tile rows grow with the number of categories.
   - "Trending this week ⚡": the featured products, a horizontal row of up to 12.
   - The gold "Got a school book list?" strip (→ WhatsApp with "Hi, here is my school book list:").
   - "All products": the paged grid (60 per page, "Load more" link as today).
3. **Category page** (`c`): a light hero (name, item count, category icon), then the filter chips
   (All (n) · On offer · Under ₹10 · ₹10–₹50 · Above ₹50), a sort select, and the 2-column grid.
4. **Search** (`q`): the same chips, sort and grid, with "No results for … — ask us on WhatsApp" as
   today.
5. Bottom nav: Home · Categories · Offers · Orders · Profile. Home, Categories and Offers are links
   (Categories opens a server-rendered sheet listing all categories with icons and counts). Orders and
   Profile are script-only and hidden until the script runs.
6. A floating blue cart bar ("3 items · ₹275 — View cart ›") above the nav whenever the cart isn't
   empty.

**Desktop and tablet-width layout (≥ 900 px)** *(my call)*: the tablet mockup's layout. A header with
the search box in the middle and cart, Orders and Profile icons on the right; the category rail on
the left; hero, chips and a 4–5 column grid. There's no bottom nav at this width.

**Product card:** a white image well with the medium photo (or the category 3D icon at 56 % when there
is no photo), a coral "N% OFF" badge when MRP > price (rounded down), the name (2 lines), the unit or
pack size, and the price (800) with the MRP struck through. Then:
- **Without JS:** the existing "Ask on WhatsApp" link.
- **With JS:** a blue outlined cart button, which becomes a − qty + stepper once the item is in the
  cart.

Each card carries `data-id`, `data-name`, `data-price` (paise), `data-unit` and `data-thumb`.

### Cart, Orders, Profile (script, `localStorage` only)

- **Storage:**
  - `pbd.cart.v1`: `[{id, name, pricePaise, unit, thumb, qty}]`.
  - `pbd.orders.v1`: the last 20 sent orders, `{at, lines, totalPaise, mode, address}`.
  - `pbd.profile.v1`: `{name, address}`.
  - Corrupt JSON is treated as empty.
- **Fresh prices:** when a page shows a product that's already in the cart, the cart entry's name,
  price and thumb are updated from that card *(my call: stale prices fix themselves as customers
  browse; the shop confirms on WhatsApp anyway)*.
- **Quantity:** 1–99 per line. A line goes when it reaches 0.
- **Cart sheet:**
  - Lines with thumb, stepper and line total, then an Items/Total bill.
  - A Pickup | Delivery toggle (default **Pickup**). Delivery shows a required address box (≤ 200
    characters, prefilled from Profile).
  - A name field shown only when Profile has no name (optional).
  - Notes: "No online payment. We'll confirm on WhatsApp and keep it ready." With Delivery, also
    "Delivery charge, if any, confirmed on WhatsApp."
  - A live preview of the exact message, then a **Send order on WhatsApp** button.
- **Message (English; Hindi when `lang=hi`)**, built by one pure function `orderText(cart, opts)`:
  ```
  Hi Pooja Book Dipo, I'd like to order:
  • 2 × Long Register 200 Pages — ₹180
  • 3 × Chart Paper (per sheet) — ₹30
  Total: ₹210
  🛵 Delivery to: House 12, Lane 3, near Army Public School
  — Rahul
  ```
  Pickup replaces the delivery line with `🏪 I'll pick it up from the shop`. The name line is left out
  when there's no name.
- **Send** opens `https://wa.me/918318992679?text=…` (the number comes from `SHOP_WHATSAPP`, as
  today). It also saves the order to Orders as "Opened in WhatsApp" and empties the cart. We can't
  know whether the customer actually pressed send in WhatsApp, so the wording doesn't claim it.
- **Orders tab:** newest first, with date, total and items. **Order again** puts the lines back at their
  last known prices and opens the cart.
- **Profile tab:** name, delivery address and language. Then shop actions: Call (`tel:+918318992679`),
  WhatsApp, Directions (`SHOP_MAPS_URL`). It says "Saved only on this phone."
- With `SHOP_WHATSAPP` unset, the cart, Orders and the send button are hidden. The site browses as a
  catalogue.

### Server work

- `store.PublicQuery` gains `Filter` and `Sort`. Featured products (≤ 12) come from one extra small
  query, only on Home. The category list carries a visible product count for tiles and the hero.
- Static assets are embedded with `go:embed` and served at `GET /assets/{name}` with
  `Cache-Control: public, max-age=31536000, immutable`. Names carry a content hash or version
  (e.g. `app.3f9c.js`), so a deploy busts the cache. Assets: the script, the stylesheet, the woff2
  font (latin subset), the icons and the Fluent licence. Unknown names get the JSON 404.
- Same rate limiter and `Cache-Control: public, max-age=60` for the page as today.

## Shop tablet

- **Header:** logo, name, tagline, search box, Hindi toggle, Scan button (when enabled, as today), the
  "Browse from home" QR pill with the WhatsApp mark (the existing QR of `SERVER_URL`), and a cart icon
  with badge.
- **Left rail:** All items, then each category with its line icon. Selected: ice-blue background with a
  blue left bar.
- **Main:**
  - The category hero (name, item count, 3D icons).
  - The same filter chips and price sort as the website, done in the Room query.
  - The product grid (adaptive, about 5 columns on a 10" landscape tablet). PRICE_LIST categories
    show restyled rows instead of tiles, as today.
  - With "All items" and no search, a "Trending this week" row sits above the grid.
- **Detail:** the photo pager with pinch zoom on the left (unchanged). On the right: name, price (large),
  MRP struck, OFF badge, pack size, an **Add to list** button, and "Ask at the counter".
- **Counter list** *(my call)*:
  - Cart buttons on cards add to an in-memory list (not saved to disk).
  - A floating bar ("N items · ₹X — Show at counter") opens a full-screen, large-type list with
    quantities, the total and **Clear list**.
  - The list clears itself when the idle slideshow starts (`SLIDESHOW_MS`, 90 s), ready for the next
    customer.
  - Nothing is sent anywhere.
- **Restyled to the kit:** the idle slideshow, the disconnected and "Last updated" banners, Pair and
  Scan. Touch targets stay ≥ 56 dp.

## Family app

- `ShopfrontTheme` takes the palette, the bundled font and the shapes, so every Material component
  restyles at once.
- **Catalogue:**
  - A gradient top bar with the title and the attention badge (coral).
  - A white rounded search box and the category chips.
  - Product rows as cards: 56 dp photo (or the category 3D icon), name, category, and a coral "Hidden"
    tag when hidden. "Changed by" text and the price sit in a blue pill.
  - A blue "Add product" FAB.
  - The price sheet is unchanged apart from styling.
- **Product edit:**
  - The same fields in the same order, grouped into cards: Photos, Details, Price, Display.
  - Save sits in a bottom bar.
- **Admin home:** entries as icon tiles. Other admin screens get the theme only, plus spacing.
- **Chooser and sign-in:** a gradient hero with the logo above the existing buttons.
- Every existing `testTag`, string, and the order of controls stays. New strings come in English and
  Hindi.

## Testing

- **Go:**
  - Filters and sort (incl. tie order and paging across filter edges).
  - `noindex` with `f`/`sort`.
  - Featured row only on Home.
  - Assets served with immutable caching; unknown asset → JSON 404.
  - The no-JS card still has the Ask link.
  - Data attributes carry no private fields (extend the "Asha"/stock privacy test).
- **Script:**
  - `orderText` and the cart reducer are pure functions in their own file.
  - `node --test` runs a small test (pickup, delivery, Hindi, units, empty name, qty clamp, corrupt
    storage). It runs in the server CI job; the runner has Node.
- **Android:**
  - Existing unit and instrumented tests keep passing with their tags.
  - New tests: counter list add/clear-on-slideshow, chips/sort query, category icon mapping.
- **Visual check:**
  - Headless Chrome screenshots of the website at 380 px and 1280 px, compared by eye with
    the mockup file before deploy.
  - For the app, the owner's tablet and phone checks (owner-hands item).

## Rollout

- **Plan 1 (website):** merge to `main`. The push deploys the server, so **ask the owner before
  pushing** (it touches the VM). Then verify live.
- **Plan 2 (app):** CI instrumented tests on `verify/*`, then main. The tablet sees it with the first
  app release.

## Left to the builder

Exact spacing, the icon pick per keyword, the Hindi wording of new strings (listed for the owner to
check), carousel timing details, and how the assets get their version names.

## Settled after the builder check *(all my calls)*

1. **Assets are fetched, not supplied by the owner.**
   - Icons: Fluent Emoji 3D PNGs from `github.com/microsoft/fluentui-emoji` (`assets/<Name>/3D/<name>_3d.png`, MIT). Use pencil, pen, notebook, books, open book, paperclip, wrapped gift, artist palette, label, memo, crayon, triangular ruler, backpack and scissors.
   - Font: Plus Jakarta Sans from `github.com/google/fonts` (OFL), subset to Latin woff2 for the web and as TTFs in `res/font` for the app.
   - Commit them with their licence files.
   - The builder composes the banner collages from this set.
2. **PRICE_LIST rows get the cart button (web) and "Add to list" (tablet) too.** Units always show in the cart and message: "3 × Chart Paper (per sheet) — ₹30".
3. **An empty `SHOP_WHATSAPP` hides everything WhatsApp:** the cart, Orders, Send, the per-product Ask links, the book-list strip, banner slides 2–3 and the Profile WhatsApp button. Today's page already hides Ask links when it's empty.
4. **No "copy my order" fallback.** Orders are per browser, and the page says "Saved only on this phone". Send is a plain `<a href>` to `wa.me`, kept up to date as the cart changes. Its click handler saves the order and empties the cart, so there's no popup to block.
5. **Offers:**
   - `mrp_paise` is nullable. "On offer" means `mrp_paise IS NOT NULL AND mrp_paise > price_paise`.
   - Only the **All (n)** chip shows a count. Other chips show no counts.
   - Tile and hero counts come from one `GROUP BY category_id` query over visible products.
6. **Android targets:** 56 dp touch targets and about 5 columns on 10" are design targets, not test assertions. There are no screenshot or golden tests.
7. **"Trending this week" = `is_featured` products (max 12),** the same set on the website and the tablet. The label is the owner's chosen wording; the family decides what's featured.
