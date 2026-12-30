# Shopfront server API v1: reference for the Android app

Written from the server code at commit `190c1ec` (`server/internal/api`, `server/internal/store`). If this file and the code disagree, the code is right and this file must be fixed.

## Basics

- Base URL: `BuildConfig.SERVER_URL` (`https://poojabookdipo.armymedicinesupplier.in`, the server's `PUBLIC_BASE_URL`). API paths start with `/api/v1`. Bodies are UTF-8 JSON.
- Auth header: `Authorization: Bearer <token>`. Session tokens start with `s_` and last 90 days. Device tokens start with `d_`, never expire and can be revoked.
- Auth kinds used below:
  - **none**: no token needed; rate-limited per IP.
  - **user**: an ACTIVE user, OWNER or ADMIN.
  - **admin**: an ACTIVE ADMIN.
  - **device**: a paired tablet.
  - **user/device**: either.
- Booleans are `true`/`false`. Unset nullable fields are `null`. Money is integer paise, 0 to 100,000,000.
- Strings are trimmed before storing. Length limits count characters, not bytes.
- Timestamps are UTC ISO-8601. Each of these parses with `Instant.parse`:
  - row stamps: `2026-12-10T10:00:00.000000000Z`, always 9 fraction digits
  - `changed_at` in `price_conflict`: RFC 3339 with nanoseconds, trailing zeros trimmed
  - `expires_at`: RFC 3339, no fraction
- JSON bodies are capped at 1 MiB and media uploads at 2 MiB (2,097,152 bytes).
- Unknown keys:
  - Catalogue, photo, price, bulk, pairing, redeem and taps bodies **reject unknown keys** with 422 `validation`, and `field` names the key.
  - `auth/google` and `PATCH /users/{id}` ignore unknown keys.
- An unknown path or a wrong method gets 404 `not_found` as JSON.

### Errors

Every error looks like `{"error":{"code":"…","message":"…", …extra}}`. A 422 `validation` usually adds `"field"`. The `message` is English only, so build the UI text from `code` and the extras.

| Status | code | When |
|---|---|---|
| 401 | `unauthenticated` | Token missing, unknown, expired or revoked. Also: Google token bad or email unverified |
| 403 | `pending_approval` | User not approved yet (on sign-in, or on a stored session) |
| 403 | `disabled` | User disabled |
| 403 | `forbidden` | Device token on a user route; user token on `/taps`; owner on an admin route |
| 404 | `not_found` | Unknown id or path; pairing code unknown, used or expired; no release published |
| 409 | `already_exists` | A create whose id is already taken, even by a deleted row |
| 409 | `duplicate_barcode` | Another live product has this barcode |
| 409 | `price_conflict` | `base_price_paise` ≠ the current price. Extras: `current_price_paise`, `changed_by`, `changed_at` |
| 409 | `already_undone` | The bulk change was already undone |
| 409 | `undo_expired` | The bulk change is older than 24 h |
| 410 | `deleted` | The target product or photo is tombstoned, or the bulk category is deleted |
| 413 | `too_large` | Media body over 2 MiB |
| 422 | `validation` | Bad body or field, missing `Idempotency-Key`, key over 200 characters, upload cut off |
| 422 | `hash_mismatch` | Media body's SHA-256 ≠ the `{sha}` in the path |
| 429 | `rate_limited` | Rate limit hit. No `Retry-After` header is sent |
| 500 | `internal` | Server fault; retry |
| 503 | (none) | `/healthz` only: `{"ok":false,"db":false}` |

## Idempotency (`Idempotency-Key` header)

- **Required** on every route marked "key" below. Without it the server answers 422 `validation` "Idempotency-Key required". The key can be at most 200 characters.
- **Not needed** on `auth/google`, `auth/logout` or `devices/redeem`, nor on any GET. The server ignores the header on those routes.
- Keys are scoped per actor (user id or device id) and kept for 30 days.
- The first response with status < 500 is stored. Every later request with the same actor and key gets it again, with the same status and the same bytes.
- Errors are stored too: 404, 409, 410, 413 and 422 replay forever under that key.
- These responses are **not stored**:
  - 5xx
  - anything the auth or rate-limit layer answers (401, 403, 429), because that layer runs before the idempotency layer
  - a 422 for a missing or too-long key
  - 422 "Upload incomplete." on `PUT /media`
- **The same key with a different body replays the first response.** The server raises no error and does not apply the new body.
- Two requests with the same key at the same time: the second waits and then replays the first.

## Rate limits (in memory, one process)

- **Per token**: 120 requests/min, burst 30. Applies to every request with a real token, including PENDING or DISABLED users, which then get 403.
- **Per client IP**: 20 requests/min, burst 10. Applies to:
  - `POST /auth/google`
  - `POST /devices/redeem`
  - `GET /app/latest`
  - `GET /app`
  - **any guarded request with a missing, unknown, expired or revoked token**
- **Not limited**: `GET /healthz`, `GET /media/...` and unknown paths.
- The client IP is the last `X-Forwarded-For` entry that Caddy adds. All devices on the shop Wi-Fi share one public IP, so they share one IP bucket.

## Row shapes (one shape for GET responses, write responses and `/changes`)

**Category**

| Field | Type |
|---|---|
| `id` | string |
| `name_en` | string |
| `name_hi` | string or null |
| `sort_order` | int |
| `display_style` | `"TILES"` or `"PRICE_LIST"` |
| `is_hidden` | bool |
| `seq` | int |
| `deleted` | bool |
| `updated_at` | string |
| `updated_by` | user id or null |
| `updated_by_name` | string or null |

**Product**

| Field | Type |
|---|---|
| `id` | string |
| `category_id` | string |
| `name_en` | string |
| `name_hi` | string or null |
| `search_aliases` | string or null |
| `price_paise` | int |
| `unit` | `"PIECE"`, `"METRE"`, `"SHEET"`, `"PACK"`, `"DOZEN"` or `"KG"` |
| `pack_size` | string or null |
| `mrp_paise` | int or null |
| `barcode` | string or null |
| `stock_qty` | int or null |
| `is_featured` | bool |
| `is_hidden` | bool |
| `seq` | int |
| `deleted` | bool |
| `updated_at` | string |
| `updated_by` | user id or null |
| `updated_by_name` | string or null |

`updated_by` and `updated_at` describe the last write of **any** field, price included. They are not specific to price changes.

**Photo**

| Field | Type |
|---|---|
| `id` | string |
| `product_id` | string |
| `position` | int, 0 to 3 (0 = cover) |
| `sha_thumb` | string |
| `sha_medium` | string |
| `sha_full` | string |
| `width` | int |
| `height` | int |
| `created_at` | string |
| `seq` | int |
| `deleted` | bool |
| `updated_at` | string |
| `updated_by` | user id or null |

A photo row has no `updated_by_name`.

**User**: `{id, email, display_name, role: "OWNER"|"ADMIN", status: "PENDING"|"ACTIVE"|"DISABLED"}`. A user id is an opaque 22-character string, **not** a UUID.

## Routes

| Method and path | Auth | Key | Success |
|---|---|---|---|
| GET `/healthz` | none (no limit) | no | 200 `{ok, db}` |
| POST `/api/v1/auth/google` | none | no | 200 |
| POST `/api/v1/auth/logout` | user | no | 204 |
| GET `/api/v1/me` | user | no | 200 User |
| GET `/api/v1/users` | admin | no | 200 `{"users":[User]}` |
| PATCH `/api/v1/users/{id}` | admin | yes | 200 `{"user":User}` |
| POST `/api/v1/categories` | user | yes | 201 Category |
| PATCH `/api/v1/categories/{id}` | user | yes | 200 Category |
| POST `/api/v1/products` | user | yes | 201 Product |
| GET `/api/v1/products/{id}` | user | no | 200 Product |
| PATCH `/api/v1/products/{id}` | user | yes | 200 Product |
| DELETE `/api/v1/products/{id}` | user | yes | 204 |
| PUT `/api/v1/products/{id}/price` | user | yes | 200 Product |
| GET `/api/v1/products/{id}/price-history` | user | no | 200 `[PriceChange]` |
| PUT `/api/v1/media/{sha}` | user | yes | 201 or 200 `{sha, size}` |
| POST `/api/v1/products/{id}/photos` | user | yes | 201 Photo |
| PATCH `/api/v1/photos/{id}` | user | yes | 200 Photo |
| DELETE `/api/v1/photos/{id}` | user | yes | 204 |
| POST `/api/v1/bulk-price/preview` | admin | yes | 200 `[BulkLine]` |
| POST `/api/v1/bulk-price/apply` | admin | yes | 201 `{bulk_id, changed}` |
| POST `/api/v1/bulk-price/{id}/undo` | admin | yes | 200 `{reverted, kept}` |
| GET `/api/v1/bulk-price/{id}/undo-preview` | admin | no | 200 `{reverted, kept}` |
| POST `/api/v1/devices/pairing-codes` | admin | yes | 201 |
| POST `/api/v1/devices/redeem` | none | **no** | 201 |
| GET `/api/v1/devices` | admin | no | 200 `[DeviceRow]` |
| DELETE `/api/v1/devices/{id}` | admin | yes | 204 |
| POST `/api/v1/taps` | device | yes | 200 `{accepted}` |
| GET `/api/v1/stats/top-products` | admin | no | 200 `[TopProduct]` |
| GET `/api/v1/app/latest` | none | no | 200 |
| GET `/app` | none | no | 200 HTML download page |
| GET `/api/v1/banners` | admin | no | 200 `[Banner]` |
| POST `/api/v1/banners` | admin | yes | 201 Banner |
| PATCH `/api/v1/banners/{id}` | admin | yes | 200 Banner |
| DELETE `/api/v1/banners/{id}` | admin | yes | 204 |
| GET `/api/v1/changes` | user/device | no | 200 ChangesPage |
| GET `/media/<sha>.webp`, `/media/app/shopfront-<n>.apk` | none (no limit) | no | 200 file |

The auth layer adds its codes on top of each route's own: 401, 403 `pending_approval`/`disabled`/`forbidden` and 429.

### Auth and users

- **POST `/auth/google`** with `{"id_token":"<Google ID token>"}`.
  - The token's audience must be one of the server's `GOOGLE_CLIENT_IDS`, which hold the Web client ID used as `serverClientId`.
  - 200 returns `{"session_token":"s_…","user":User}`.
  - 401 `unauthenticated`: the token is bad or the email is unverified.
  - 403 `pending_approval` or `disabled`: **no token is issued**. Signing in again is the only way to check whether the user has been approved.
  - A new user becomes OWNER/PENDING, except the email equal to `ADMIN_EMAIL` (case-insensitive), which becomes ADMIN/ACTIVE.
  - Signing in again refreshes only the email and display name.
- **POST `/auth/logout`**: 204, revokes this session. Only ACTIVE users can call it; PENDING and DISABLED users get 403, so the app just drops the token locally.
- **GET `/me`**: 200 User, not wrapped. Use it to refresh the role and status after sign-in.
- **PATCH `/users/{id}`** with `{"status"?:"PENDING"|"ACTIVE"|"DISABLED","role"?:"OWNER"|"ADMIN"}`.
  - 422 if neither field is given, a value is invalid, or the admin tries to disable or demote themselves.
  - 404 `not_found` for an unknown user.

### Catalogue writes

- **POST `/categories`** with `{id, name_en, display_style, name_hi?, sort_order?, is_hidden?}`.
  - `id` is a lowercase UUIDv7.
  - `name_en` is 1 to 120 characters; `name_hi` is at most 120.
  - `sort_order` defaults to 0 and `is_hidden` to false.
  - Errors: 409 `already_exists`, 422.
- **PATCH `/categories/{id}`** takes any subset of the create keys except `id`. Errors: 404, 422.
- Categories have **no** delete route and no GET-by-id route.
- **POST `/products`** with `{id, category_id, name_en, price_paise, unit?, name_hi?, search_aliases?, pack_size?, mrp_paise?, barcode?, stock_qty?, is_featured?, is_hidden?}`.
  - `price_paise` is required and must not be null.
  - `unit` defaults to `PIECE` when absent; `null` is a 422.
  - Limits: `name_hi` ≤ 120, `search_aliases` ≤ 300 and `pack_size` ≤ 120 characters; `stock_qty` ≥ 0.
  - `barcode` must match `^[0-9A-Za-z-]{4,64}$`.
  - `category_id` must exist and not be deleted, otherwise 422 with `field` `category_id`.
  - The create also writes a price-history row with `old_paise: null`.
  - Errors: 409 `already_exists`, 409 `duplicate_barcode`, 422.
- **PATCH `/products/{id}`** takes any subset of the create keys except `id` and `price_paise`.
  - Sending `price_paise` gets 422 "use PUT /price".
  - An absent key is left unchanged.
  - `null` clears a nullable field: `name_hi`, `search_aliases`, `pack_size`, `mrp_paise`, `barcode` or `stock_qty`.
  - `null` on any other field is a 422, and so is an empty patch `{}`.
  - Errors: 404, 410 `deleted`, 409 `duplicate_barcode`, 422.
- **DELETE `/products/{id}`**: 204 tombstones the product. Errors: 404, 410 if it is already deleted. **The product's photo rows are not tombstoned.**
- **PUT `/products/{id}/price`** with `{"price_paise":int,"base_price_paise":int}`. Both are required and must not be null.
  - New price equals the current price: 200 with the row unchanged. No seq and no history row are written, even when the base differs.
  - Base differs from the current price: 409 `price_conflict`. The extras are `current_price_paise` (int), `changed_by` (the display name on the latest price-history row; can be `""`) and `changed_at`.
  - Otherwise: 200 with the new row, a new seq and a history row.
  - Errors: 404, 410.
- **GET `/products/{id}`**: 200 with the row, **even when `deleted: true`**; 404 if it is unknown. Photos are not included.
- **GET `/products/{id}/price-history`**: 200 with a top-level array, newest first. Each entry is `{id:int, product_id, old_paise:int|null, new_paise:int, changed_by:<user id>, changed_by_name:string|null, changed_at, bulk_id:string|null}`. 404 for an unknown product. A deleted product still returns 200.

### Media and photos

- **PUT `/media/{sha}`**: the body is the raw WebP bytes, not multipart.
  - `{sha}` is the 64-character lowercase hex SHA-256 of exactly those bytes.
  - Send `Content-Type: image/webp` (not checked) and a `Content-Length`.
  - The upload may take up to 2 minutes.
  - 201 `{"sha","size"}`: the file is stored. 200 with the same body: the file already existed. Treat both as success.
  - 413 `too_large`.
  - 422 `validation`: the sha is malformed (`field` `sha`), the body is "Not a WebP image." (it must start with `RIFF....WEBP`), or the upload was cut off. "Upload incomplete." is **not stored**, so retry it with the same key.
  - 422 `hash_mismatch`.
- **POST `/products/{id}/photos`** with `{id, position, sha_thumb, sha_medium, sha_full, width, height}`.
  - `position` is 0 to 3; `width` and `height` are 1 to 10000.
  - All three files must already be uploaded, otherwise 422 with `field` naming the first missing sha and the message "upload media first".
  - Errors: 409 `already_exists` (the photo id), 404 (the product), 410 (the product is deleted).
  - The server does not limit how many live photos a product has, and does not check that positions are unique.
- **PATCH `/photos/{id}`** with `{"position":0..3}`: 200 Photo. Errors: 404, 410.
- **DELETE `/photos/{id}`**: 204 tombstones the row. The files are never deleted. Errors: 404, 410.
- **GET `/media/<64-hex>.webp`** and **GET `/media/app/shopfront-<digits>.apk`** are public.
  - 200 sends `Cache-Control: public, max-age=31536000, immutable`, `Content-Type` `image/webp` or `application/vnd.android.package-archive`, and supports Range requests.
  - A missing file, or any other name, gets 404 JSON with **no** cache header.
  - A download may take up to 10 minutes.

### Website posters (admin)

**Banner**: `{id, sha, title, link_kind, link_id, link_label, position, active, created_at, updated_at}`.

- `link_kind` is `"NONE"`, `"CATEGORY"` or `"PRODUCT"`; `link_id` is null for `NONE`.
- `link_label` is the target's `name_en`; it is null for `NONE` and when the target is gone.
- `position` is 0-based, in website order. Banners are website-only and are **not** in the changes feed.

Routes:

- **GET `/banners`**: a top-level array by position, inactive ones included.
- **POST `/banners`** with `{sha, link_kind, title?, link_id?}`.
  - Upload the WebP first with `PUT /api/v1/media/{sha}`.
  - `title` is at most 80 characters.
  - The new banner is active and goes last.
- **PATCH `/banners/{id}`** takes any subset of `{title, link_kind, link_id, active, position}`. Errors: 404.
  - To clear a link send `{"link_kind":"NONE"}`. A bare `"link_id":null` does nothing.
  - The link target is checked only when the link changes.
- **DELETE `/banners/{id}`**: 204. The image file is kept. Errors: 404.
- **Errors for POST and PATCH**:
  - 422 `validation` with `field` `sha` (POST only: malformed or not uploaded), `title`, `link_kind` or `link_id` (including a missing target).
  - 409 `too_many_banners`: at most 10 banners can be active.

### Changes feed

`GET /api/v1/changes?since=<int ≥ 0, default 0>&limit=<int ≥ 1, default 500, capped at 1000>`. A bad value gets 422.

```json
{"changes":[
  {"kind":"category","seq":1,"data":{…Category row…}},
  {"kind":"product","seq":2,"data":{…Product row…}},
  {"kind":"photo","seq":3,"data":{…Photo row…}}],
 "next":3,"has_more":false}
```

- One mixed list, ordered by `seq`. It returns each row whose **current** `seq` is greater than `since`, once, with its latest state, tombstones included (`deleted: true`). `kind` is `category`, `product` or `photo`; ignore any other kind.
- `next` is the seq of the last change on the page, or `since` when the page is empty. Store it as the cursor and loop while `has_more` is true.
- Each write takes one new global seq per changed row. A bulk apply or undo takes one seq per product.
- **A row's order follows its latest change.** A photo can come before its product, and a product before its category, even on an earlier page. Don't use foreign keys in Room; resolve the links when reading.
- A row comes again only when it changes again. Some writes take no seq:
  - a price set to its current value
  - a refused write
  - a photo write, which takes a seq for the photo row but not for the product row
- Users and devices both see hidden rows. Filtering is up to the app.

### Bulk price (admin, online only)

- **Request body**, the same for preview and apply: `{"category_id":…, "mode":"ADD_RUPEES"|"ADD_PERCENT", "amount":int, "round_to":100|500|1000}`.
  - `amount` is whole rupees (−1,000,000 to 1,000,000) or whole percent (−100 to 1000). **Integers only.**
  - `round_to` is in paise.
- **Rounding**: the new price rounds up for a rise and down for a fall, never goes below 0, and is computed exactly in integers.
- **POST `/bulk-price/preview`**: 200 with `[{product_id, name, old_paise, new_paise}]`, ordered by name. It lists only the live products (hidden ones included) whose price would change, and may be `[]`. It writes nothing.
- **POST `/bulk-price/apply`**: 201 `{"bulk_id":<UUIDv7>,"changed":int}`.
  - The server **recomputes from the current prices**. If prices changed since the preview, the result can differ from it.
  - If nothing would change: 422 `validation` with `field` `amount`.
- **Errors for preview and apply**:
  - 404: unknown category
  - 410: deleted category
  - 422: a new price above 100,000,000 (`field` `amount`), or a bad field
- **No route lists past bulk changes.**
- **GET `/bulk-price/{id}/undo-preview`** and **POST `/bulk-price/{id}/undo`**: 200 `{"reverted":int,"kept":[{product_id, name, changed_by:<display name>}]}`.
  - A product changed again after the bulk is **kept**. A product deleted since is neither reverted nor kept.
  - Errors: 404, 409 `already_undone`, 409 `undo_expired` (more than 24 h after the apply).

### Tablet pairing and devices

- **POST `/devices/pairing-codes`** (admin, key) with `{"name":<1–60 chars>,"pin":<exactly 6 ASCII digits>}`. Returns 201 `{"code","expires_at","qr_payload"}`.
  - `qr_payload` is a **string** holding JSON: `{"v":1,"server":"<PUBLIC_BASE_URL>","code":"<code>"}`.
  - The code is 22 base64url characters, single use, and valid for 10 minutes. Use `expires_at` for the countdown.
- **POST `/devices/redeem`** (none, IP-limited, **not idempotent**) with `{"code":"<code>"}`.
  - 201 `{"device_id":<UUIDv7>,"device_token":"d_…","name","pin_hash"}`.
  - 404 `not_found` for an unknown, used or expired code. Those three cases can't be told apart.
- **PIN hash format**: `pbkdf2-sha256$<iterations>$<salt>$<hash>`.
  - Salt and hash use standard base64 (with `+` and `/`) without padding; the hash is 32 bytes. Iterations are 100,000 today; read the count from the string.
  - Fixture: PIN `123456` gives `pbkdf2-sha256$100000$c2hvcGZyb250LXRlc3QtMQ$ZY/ufcTChXZ1RqlZ5l7xEukhWboguSihTusqBHchGUc`. It verifies on JVM 17 with `PBKDF2WithHmacSHA256`, a 256-bit key and `Base64.getDecoder()`.
- **GET `/devices`** returns `[{id, kind:"DISPLAY", name, paired_by:<user id>, created_at, last_seen_at:string|null, revoked_at:string|null}]`, revoked devices included.
- **DELETE `/devices/{id}`**: 204, even if the device is already revoked; 404 for an unknown id. After that, the device token gets 401.

### Taps and stats

- **POST `/taps`** (device, key) with `{"counts":[{"product_id":<UUIDv7>,"day":"YYYY-MM-DD","count":1..100000}]}` and 1 to 1000 entries. Returns 200 `{"accepted":n}`.
  - Counts are **added** to what is already stored, so the same rows sent with a new key count twice.
  - Any bad entry gets 422 for the whole batch, and that 422 is stored under the key.
  - Unknown products are accepted; the stats leave them out.
- **GET `/stats/top-products?days=1..365`** (default 7) covers today in the shop time zone (IST) plus the `days−1` days before.
  - Returns 200 `[{product_id, name_en, count}]`, at most 20, sorted by count descending then name. Deleted products are left out.
  - 422 for a bad `days`.

### App release feed

- **GET `/app/latest`** (none, IP-limited) returns 200 `{"version_code":int,"version_name":string,"url":string,"sha256":<64 lowercase hex>,"notes":string|null,"min_supported_version_code":int}`.
  - `url` is absolute: `<PUBLIC_BASE_URL>/media/app/shopfront-<version_code>.apk`.
  - 404 `not_found` means nothing is published; treat that as "no update".
- **GET `/app`** is the HTML download page.

## Rules the app must follow

1. **IDs**: category, product and photo ids are lowercase UUIDv7 made on the device, matching `^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$`. Tap `product_id`s must match it too, so benchmark or seed data must use real UUIDv7s. Device ids and bulk ids from the server are UUIDv7; user ids are opaque strings.
2. **To clear a field, send JSON `null`, not `""`.** The server stores `""` as it is, so a Hindi name or alias would become blank text instead of being unset, and a `""` barcode is a 422.
3. **Send only the changed keys** in a PATCH. Never send row-only fields (`seq`, `deleted`, `updated_*`, `created_at`); they get a 422 unknown field. Prices change only through `PUT /price`, with `base_price_paise` = the price the editor saw.
4. **One key per distinct request.** A reused key replays the first response, even for a different body.
   - When an op is edited or retried after a refusal (an attention entry), give it a **new** `opId`. Otherwise it gets the stored 409/422 back for 30 days.
   - Resolving a price conflict with "set mine" means a new `SetPrice` with `base` = `current_price_paise` and a new key.
5. **Bulk keys**: use a **fresh key for every preview**. Mint the apply key when the confirmed preview is shown, and reuse it only to retry that same confirm. After apply, compare `changed` with the number of preview lines and say so if they differ.
6. **Direct admin writes** (pairing code, user patch, device revoke, bulk undo) are not outbox ops. Each still needs a key: make a fresh UUID per user action and reuse it only for a retry of that action.
7. **Photos of deleted products stay `deleted: false`.**
   - Every photo query, the cover join and the prefetch list must filter by the product's `deleted` flag.
   - Adding a photo to a deleted product gets 410.
   - When a product is tombstoned, drop or hide its photos locally.
8. **No Room foreign keys between categories, products and photos.** The feed order follows each row's latest change, not its parent's.
9. **A row the app skips while it has a pending op is not sent again** unless it changes again.
   - Apply the row each successful write returns, when its `seq` is ≥ the local one.
   - Re-apply or re-fetch skipped rows after the op drains. `GET /products/{id}` exists; categories and photos have no GET-by-id.
10. **Redeem is not idempotent.** If its response is lost (a timeout after sending), the code is already used. Ask the admin for a new QR code; the orphan device (`last_seen_at` null) should be revoked.
11. **QR payload**: parse `qr_payload` as JSON, check `v == 1` and that `server` equals `SERVER_URL`, then send only `code` to redeem.
12. **Rate limits**: per token 120/min with burst 30; per IP 20/min with burst 10; the shop Wi-Fi is **one IP**.
    - `auth/google`, `redeem`, `app/latest`, `/app` and **every request carrying a dead or missing token** share one bucket per IP.
    - A device that keeps calling with a dead token can therefore lock every phone and the tablet on the shop Wi-Fi out of sign-in, pairing and update checks. **After a 401, stop all background calls with that token** (pull loop, outbox, prefetch, tap upload) until the user signs in again or the tablet is re-paired.
    - Pace an outbox drain: after the first ~25 requests, wait at least 0.5 s between requests.
    - On 429, wait about 15 to 30 s; no `Retry-After` is sent. Don't let WorkManager's exponential backoff grow on 429s.
13. **Taps**: send at most **500 rows per batch**, each batch with its own key.
    - Before the first attempt, persist the batch's exact rows and its key. A retry must resend the identical batch, not a re-slice: new past-day rows appear after midnight.
    - On 2xx, delete exactly those rows.
    - On 422, don't retry that key (the 422 is stored). Drop or repair the batch and log it.
    - On 401 or 403, stop.
14. **Uploads**:
    - Upload all three sizes, then the photo row.
    - Each file must be at most 2 MiB; re-encode at a lower quality if it is larger.
    - The `sha` is the lowercase hex SHA-256 of the exact bytes sent.
    - 200 and 201 both mean done.
15. **Deletes**: a 410 `deleted` on `DELETE /products/{id}` or `DELETE /photos/{id}` means the item is already gone, so treat it as done.
16. **Creates**: a 409 `already_exists` on a create sent with a key the server no longer remembers (over 30 days old, or another account) means the row exists. Re-fetch it rather than flag it.
17. **Keys are per actor.** Don't let one account's outbox drain under another account's session: the server won't recognise the first account's keys and will apply those ops again.
18. **Barcodes**: accept only `^[0-9A-Za-z-]{4,64}$` (1D retail codes). Validate before saving so a scanned QR or URL never becomes a refused outbox op.
19. **Pending users get no session.** "Check again" means signing in again: a new Google ID token, then `POST /auth/google`. That route is IP-limited.
20. **Time**: every server time is UTC. Show it in IST. A tap's `day` is the IST date.
21. **Release feed**: a 404 from `/app/latest` means no update. Verify the APK's SHA-256 against `sha256` before installing.
22. **"Changed by" names**:
    - In price history, `changed_by` is a user id; show `changed_by_name`.
    - In `price_conflict` and in bulk `kept`, `changed_by` is already a display name.
    - On a row, `updated_by_name` is whoever last changed any field.
