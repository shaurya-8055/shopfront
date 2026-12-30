// Pure cart + WhatsApp message logic. No DOM, no storage: callers pass strings in.
export const MAX_QTY = 99, MAX_ORDERS = 20, ADDRESS_MAX = 200, NAME_MAX = 60;

export const rupees = (p) => "₹" + (p % 100 ? (p / 100).toFixed(2) : p / 100);

const json = (s) => { try { return JSON.parse(s); } catch { return null; } };
const str = (v) => typeof v === "string";
const okLine = (l) => l && str(l.id) && str(l.name) && Number.isInteger(l.pricePaise) && l.pricePaise > 0 &&
  Number.isInteger(l.qty) && l.qty >= 1 && l.qty <= MAX_QTY;

export function parseList(s) {
  const a = json(s);
  return Array.isArray(a) ? a.filter(okLine) : [];
}

export function parseProfile(s) {
  const p = json(s);
  return p && str(p.name) && str(p.address) ? { name: p.name, address: p.address } : { name: "", address: "" };
}

export const qtyOf = (cart, id) => cart.find((l) => l.id === id)?.qty ?? 0;

export function setQty(cart, item, qty) {
  qty = Math.min(MAX_QTY, Math.max(0, Math.floor(qty) || 0));
  const rest = cart.filter((l) => l.id !== item.id);
  if (!qty) return rest;
  const { id, name, pricePaise, unit, thumb } = item;
  const line = { id, name, pricePaise, unit, thumb, qty };
  return cart.some((l) => l.id === id) ? cart.map((l) => (l.id === id ? line : l)) : [...cart, line];
}

export function refresh(cart, items) {
  const by = new Map(items.map((i) => [i.id, i]));
  return cart.map((l) => {
    const i = by.get(l.id);
    return i ? { ...l, name: i.name, pricePaise: i.pricePaise, unit: i.unit, thumb: i.thumb } : l;
  });
}

export const totals = (cart) => cart.reduce(
  (t, l) => ({ count: t.count + l.qty, paise: t.paise + l.qty * l.pricePaise }), { count: 0, paise: 0 });

export const canSend = (cart, mode, address) =>
  cart.length > 0 && (mode !== "delivery" || address.trim() !== "");

const clean = (s) => s.trim().replace(/\s*[\r\n]+\s*/g, ", ").replace(/\s+/g, " ");
// cut by code point (not UTF-16 unit) so waHref never sees a lone surrogate
const cut = (s, max) => Array.from(clean(s)).slice(0, max).join("").trimEnd();

const COPY = {
  en: (shop) => [`Hi ${shop}, I'd like to order:`, "Total: ", "🛵 Delivery to: ", "🏪 I'll pick it up from the shop"],
  hi: (shop) => [`नमस्ते ${shop}, मुझे यह ऑर्डर करना है:`, "कुल: ", "🛵 डिलीवरी का पता: ", "🏪 दुकान से ले जाएँगे"],
};

export function orderText(cart, { shop, lang, mode, address, name }) {
  const [head, total, deliv, pick] = COPY[lang === "hi" ? "hi" : "en"](shop);
  const who = cut(name, NAME_MAX);
  return [
    head,
    ...cart.map((l) => `• ${l.qty} × ${l.name}${l.unit ? ` (${l.unit})` : ""} — ${rupees(l.qty * l.pricePaise)}`),
    total + rupees(totals(cart).paise),
    mode === "delivery" ? deliv + cut(address, ADDRESS_MAX) : pick,
    ...(who ? ["— " + who] : []),
  ].join("\n");
}

export const waHref = (number, text) => "https://wa.me/" + number + "?text=" + encodeURIComponent(text);

export const pushOrder = (orders, order) => [order, ...orders].slice(0, MAX_ORDERS);

// auto-advance and a pause button only with several slides and motion allowed
export const carouselNeedsControls = (n, reduced) => n > 1 && !reduced;
