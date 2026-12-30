// DOM glue for the public page: cart → WhatsApp, Orders, Profile, banner carousel, sort.
// Stored and page strings go in via textContent/attributes only, never innerHTML.
const $ = (s, r = document) => r.querySelector(s), $$ = (s, r = document) => [...r.querySelectorAll(s)];

const h = (tag, a = {}, ...kids) => {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(a)) {
    if (k.startsWith("on")) e.addEventListener(k.slice(2), v);
    else if (k == "value") e.value = v;
    else if (v != null && v !== false) e.setAttribute(k, v);
  }
  e.append(...kids.flat().filter((x) => x || x === 0));
  return e;
};

// replace a box's children, keeping focus on the control with the same data-k
const swap = (box, ...kids) => {
  const k = box.contains(document.activeElement) && document.activeElement.dataset.k;
  box.replaceChildren(...kids);
  if (k) ($(`[data-k="${CSS.escape(k)}"]`, box) || $("button", box) || box).focus();
};

// sort: submit on change
const so = $(".sort");
if (so) {
  $("button", so).hidden = true;
  $("select", so).addEventListener("change", () => so.submit());
}

const C = await import("./cart.mjs?v=" + new URL(import.meta.url).searchParams.get("v"));
const { rupees, qtyOf, setQty, totals, canSend, orderText, waHref } = C;
const B = document.body, wa = B.dataset.wa, shop = B.dataset.shop, lang = B.dataset.lang;
const L = JSON.parse($("#i18n").textContent);

// carousel: next slide every 5 s, held 10 s after a touch or scroll; the pause button stops it
const S = $(".slides"), slides = S ? $$(".slide", S) : [], pb = $(".pause");
if (C.carouselNeedsControls(slides.length, matchMedia("(prefers-reduced-motion: reduce)").matches)) {
  let hold = 0, paused = false;
  for (const ev of ["touchstart", "pointerdown", "wheel", "keydown", "focusin"])
    S.addEventListener(ev, () => (hold = Date.now() + 10000), { passive: true });
  // wide screens can fit every slide: then there is nothing to advance or pause
  const over = () => S.scrollWidth > S.clientWidth + 5;
  if (pb) {
    pb.onclick = () => pb.setAttribute("aria-pressed", paused = !paused); // fixed label, state in aria-pressed
    const show = () => (pb.hidden = !over());
    show();
    addEventListener("resize", show);
  }
  setInterval(() => {
    if (paused || Date.now() < hold || document.hidden || !over()) return;
    const step = slides[1].offsetLeft - slides[0].offsetLeft, end = S.scrollWidth - S.clientWidth - 5;
    S.scrollTo({ left: S.scrollLeft >= end ? 0 : S.scrollLeft + step, behavior: "smooth" });
  }, 5000);
}
const get = (k) => { try { return localStorage.getItem(k); } catch { return null; } };
const put = (k, v) => { try { localStorage.setItem(k, typeof v == "string" ? v : JSON.stringify(v)); } catch {} };
const KC = "pbd.cart.v1", KO = "pbd.orders.v1", KP = "pbd.profile.v1", KM = "pbd.mode.v1";

let cart = C.parseList(get(KC));
const prof = C.parseProfile(get(KP));
let mode = get(KM) == "delivery" ? "delivery" : "pickup";
let cur = "", pushed = false, back, askName;

$$(".js-only").forEach((e) => (e.hidden = false));

const thumb = (t) => /^[0-9a-f]{64}$/.test(t)
  ? h("img", { src: `/media/${t}.webp`, width: 44, height: 44, alt: "", loading: "lazy" }) : h("span", { class: "ph" });
const waIcon = $("svg.wa");
const icon = (s, n) => { const c = s?.cloneNode(true); c?.setAttribute("width", n); c?.setAttribute("height", n); return c; };
const count = (n) => (n == 1 ? L.item : L.itemsN).replace("%d", n);

const set = (it, q) => { cart = setQty(cart, it, q); put(KC, cart); paint(); };

// the "+ Add" pill, or the − qty + stepper once the item is in the cart
const ctl = (it) => {
  const q = qtyOf(cart, it.id);
  return q
    ? h("span", { class: "step" },
      h("button", { type: "button", "aria-label": `${L.less}: ${it.name}`, "data-k": "-" + it.id, onclick: () => set(it, q - 1) }, "−"),
      h("span", {}, q),
      h("button", { type: "button", "aria-label": `${L.more}: ${it.name}`, "data-k": "+" + it.id, disabled: q >= C.MAX_QTY, onclick: () => set(it, q + 1) }, "+"))
    : h("button", { type: "button", class: "cb", "aria-label": `${L.add}: ${it.name}`, "data-k": "+" + it.id, onclick: () => set(it, 1) }, L.addBtn);
};

const field = (label, tag, key, max, auto, after) => h("label", { class: "fl" }, h("small", {}, label),
  h(tag, { value: prof[key], maxlength: max, autocomplete: auto, rows: tag == "textarea" && 2,
    oninput: (e) => { prof[key] = e.target.value; put(KP, prof); after?.(); } }));

const pill = (href, text) => h("a", { class: "pill", href }, text);

const sheets = {
  cart: wa && (() => {
    if (!cart.length) return [h("p", { class: "empty" }, L.empty)];
    const t = totals(cart), del = mode == "delivery";
    const pv = h("div", { class: "pv" }), why = h("p", { class: "note err", id: "send-why" });
    const send = h("a", { class: "send", "aria-describedby": "send-why", onclick: (e) => {
      if (!canSend(cart, mode, prof.address)) return e.preventDefault();
      put(KO, C.pushOrder(orders(), { at: Date.now(), lines: cart, totalPaise: t.paise, mode, address: del ? prof.address : "" }));
      cart = []; put(KC, cart);
      setTimeout(paint); // after the link has started navigating
    } }, icon(waIcon, 20), L.send);
    const upd = () => {
      pv.textContent = orderText(cart, { shop, lang, mode, address: prof.address, name: prof.name });
      const ok = canSend(cart, mode, prof.address);
      why.textContent = ok ? "" : L.needAddress; // the only reason a non-empty cart can't be sent
      if (ok) { send.href = waHref(wa, pv.textContent); send.removeAttribute("aria-disabled"); }
      else { send.removeAttribute("href"); send.setAttribute("aria-disabled", "true"); }
    };
    upd();
    return [
      h("div", { class: "lines" }, cart.map((l) => h("div", { class: "it" }, h("span", { class: "th" }, thumb(l.thumb)),
        h("span", { class: "nn" }, l.name, h("small", {}, (l.unit ? l.unit + " · " : "") + rupees(l.pricePaise))),
        ctl(l), h("b", {}, rupees(l.qty * l.pricePaise))))),
      h("div", { class: "bill" }, h("div", {}, h("span", {}, `${L.items} (${t.count})`), h("span", {}, rupees(t.paise))),
        h("div", { class: "tot" }, h("span", {}, L.total), h("span", {}, rupees(t.paise)))),
      h("div", { class: "seg", role: "group" }, ["pickup", "delivery"].map((m) =>
        h("button", { type: "button", "aria-pressed": String(m == mode), "data-k": "m" + m,
          onclick: () => { mode = m; put(KM, m); draw(); } }, L[m]))),
      del && field(L.address, "textarea", "address", C.ADDRESS_MAX, "street-address", upd),
      askName && field(L.name, "input", "name", C.NAME_MAX, "name", upd),
      h("p", { class: "note" }, L.noPay, del && " " + L.deliveryNote),
      h("small", { class: "pl" }, L.preview), pv, why, send,
    ];
  }),
  orders: wa && (() => {
    const os = orders(), loc = lang == "hi" ? "hi-IN" : "en-IN";
    return [
      h("p", { class: "hint" }, L.ordersHint),
      os.length ? os.map((o) => h("div", { class: "ord" },
        h("div", {}, h("b", {}, new Date(o.at).toLocaleDateString(loc) + " · " + rupees(totals(o.lines).paise)),
          h("small", {}, o.lines.map((l) => `${l.qty} × ${l.name}`).join(", ")), h("small", { class: "ok" }, "✓ " + L.opened)),
        h("button", { type: "button", class: "pill", onclick: () => {
          for (const l of o.lines) cart = setQty(cart, l, qtyOf(cart, l.id) + l.qty);
          cart = C.refresh(cart, slots.map(([, it]) => it)); // current prices from this page
          put(KC, cart); paint(); location.replace("#cart");
        } }, L.again))) : h("p", { class: "empty" }, L.noOrders),
    ];
  }),
  profile: () => {
    const lk = $(".hd .lang");
    return [
      field(L.yourName, "input", "name", C.NAME_MAX, "name"),
      field(L.address, "textarea", "address", C.ADDRESS_MAX, "street-address"),
      h("p", { class: "hint" }, L.saved),
      h("div", { class: "lr" }, h("span", {}, L.language), h("a", { class: "pill", href: L.switchHref, lang: lk?.lang }, lk?.textContent)),
      h("h3", {}, L.shop), h("p", { class: "shopn" }, shop),
      h("div", { class: "acts" }, wa && pill("tel:+" + wa, L.call), wa && pill(waHref(wa, ""), "WhatsApp"), L.maps && pill(L.maps, L.directions)),
    ];
  },
};

// stored orders, newest first; lines re-validated, anything broken dropped
function orders() {
  let a; try { a = JSON.parse(get(KO)); } catch {}
  return (Array.isArray(a) ? a : []).map((o) => ({ ...o, lines: C.parseList(JSON.stringify(o?.lines)) }))
    .filter((o) => Number.isFinite(o.at) && o.lines.length);
}

const draw = () => {
  const s = $("#sheet-" + cur);
  swap(s, h("div", { class: "hh" }, h("b", {}, L[cur]),
    h("button", { type: "button", class: "x", "aria-label": L.close, onclick: close }, "×")), ...sheets[cur]().flat().filter(Boolean));
};

const bd = h("div", { class: "bd", hidden: "", onclick: () => close() });
B.append(bd);
for (const n in sheets) if (sheets[n]) for (const [k, v] of Object.entries({ tabindex: -1, role: "dialog", "aria-modal": "true", "aria-label": L[n] }))
  $("#sheet-" + n).setAttribute(k, v);

// #cart, #orders, #profile open their sheet; anything else closes it
function route(ev) {
  const x = location.hash.slice(1), n = Object.hasOwn(sheets, x) && sheets[x] ? x : "";
  if (!cur) pushed = !!ev; // only an in-page hashchange from the closed state left an entry of ours to go back to
  if (cur) $("#sheet-" + cur).hidden = true;
  if (n && !cur) back = document.activeElement;
  bd.hidden = !n;
  document.documentElement.classList.toggle("lock", !!n);
  for (const e of B.children) if (!e.id.startsWith("sheet-") && e != bd && e.tagName != "SCRIPT") e.inert = !!n;
  const was = cur;
  cur = n;
  if (n) { if (n == "cart" && was != "cart") askName = !prof.name; draw(); const s = $("#sheet-" + n); s.hidden = false; s.focus(); }
  else if (was) back?.focus();
}

function close() {
  if (pushed) return history.back();
  history.replaceState(null, "", location.pathname + location.search);
  route();
}

const cc = $("#cart-count"), bar = $("#cartbar"), cartLink = $('.hd a[href="#cart"]');
const slots = wa ? $$("[data-price] .cartslot").map((slot) => {
  const c = slot.closest("[data-price]"), d = c.dataset;
  $(".ask", c)?.setAttribute("hidden", "");
  return [slot, { id: d.id, name: d.name, pricePaise: +d.price, unit: d.unit, thumb: d.thumb }];
}) : [];

function paint() {
  if (!wa) return;
  const t = totals(cart);
  cc.textContent = t.count;
  cc.hidden = !t.count;
  cartLink.setAttribute("aria-label", t.count ? `${L.cart}: ${count(t.count)}` : L.cart);
  bar.hidden = !t.count;
  bar.replaceChildren(h("span", {}, count(t.count) + " · " + rupees(t.paise)), h("span", {}, L.viewCart + " ›"));
  for (const [slot, it] of slots) swap(slot, ctl(it)); // every copy of a product (Trending and the grid)
  if (cur == "cart") draw();
}

if (wa) { cart = C.refresh(cart, slots.map(([, it]) => it)); put(KC, cart); }
paint();
// phone categories sheet (#cats, shown by CSS :target): a modal while open; ×, the shade and Escape
// close it without adding a history entry, so Back doesn't reopen it
const cats = $("#cats"), phone = matchMedia("(max-width: 899px)");
let catsPushed = false, catsWas = false, catsBack;
const catsOpen = () => location.hash == "#cats" && phone.matches;
const closeCats = () => (catsPushed ? history.back() : location.replace("#_"));
function catsRoute(ev) {
  const open = catsOpen();
  if (open && !catsWas) catsPushed = !!ev?.type?.startsWith("hash");
  for (const [k, v] of [["role", "dialog"], ["aria-modal", "true"]]) open ? cats.setAttribute(k, v) : cats.removeAttribute(k);
  for (const e of [$(".hd"), $("main"), $("footer"), $(".bn")]) if (e) e.inert = open || !!cur;
  document.documentElement.classList.toggle("lock", open || !!cur);
  if (open && !catsWas) cats.focus();
  else if (!open && catsWas && !cur) catsBack?.focus(); // back to the link that opened it
  catsWas = open;
}
for (const a of $$(".cats .x, .shade")) a.addEventListener("click", (e) => { if (catsOpen()) { e.preventDefault(); closeCats(); } });
// the opener is recorded on click: by hashchange the browser has already moved focus to the #cats target
for (const a of $$('a[href="#cats"]')) a.addEventListener("click", () => (catsBack = a));

addEventListener("hashchange", route);
addEventListener("hashchange", catsRoute);
phone.addEventListener("change", () => catsRoute()); // rotating a tablet past 900px must not leave the page locked
addEventListener("keydown", (e) => e.key == "Escape" && (cur ? close() : catsOpen() && closeCats()));
route();
catsRoute();
