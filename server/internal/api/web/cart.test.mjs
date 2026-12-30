import test from "node:test";
import assert from "node:assert/strict";
import {
  MAX_ORDERS, rupees, parseList, parseProfile, setQty, qtyOf, refresh,
  totals, canSend, orderText, waHref, pushOrder, carouselNeedsControls,
} from "./cart.mjs";

const reg = { id: "a", name: "Long Register 200 Pages", pricePaise: 9000, unit: "", thumb: "" };
const chart = { id: "b", name: "Chart Paper", pricePaise: 1000, unit: "per sheet", thumb: "" };

test("rupees", () => {
  assert.equal(rupees(7000), "₹70");
  assert.equal(rupees(1250), "₹12.50");
  assert.equal(rupees(5), "₹0.05");
});

test("setQty", () => {
  const empty = [];
  const one = setQty(empty, reg, 1);
  assert.deepEqual(empty, []);
  assert.equal(qtyOf(one, "a"), 1);
  assert.equal(qtyOf(one, "zz"), 0);
  assert.equal(qtyOf(setQty(one, reg, 100), "a"), 99);
  assert.equal(qtyOf(setQty(one, reg, 150), "a"), 99);
  assert.equal(qtyOf(setQty(setQty(one, chart, 2), reg, 3), "a"), 3);
  assert.deepEqual(setQty(one, chart, 2).map((l) => l.id), ["a", "b"]);
  assert.deepEqual(setQty(one, reg, 0), []);
  assert.equal(one.length, 1);
});

test("parseList", () => {
  assert.deepEqual(parseList(null), []);
  assert.deepEqual(parseList("{"), []);
  assert.deepEqual(parseList("{}"), []);
  assert.deepEqual(parseList('[{"id":1}]'), []);
  const ok = { id: "a", name: "A", pricePaise: 100, qty: 2 };
  const bad = { id: "b", name: "B", pricePaise: 0, qty: 2 };
  assert.deepEqual(parseList(JSON.stringify([ok, bad])), [ok]);
});

test("parseProfile", () => {
  const none = { name: "", address: "" };
  assert.deepEqual(parseProfile("[1]"), none);
  assert.deepEqual(parseProfile(null), none);
  assert.deepEqual(parseProfile('{"name":"Rahul","address":"X"}'), { name: "Rahul", address: "X" });
});

test("refresh", () => {
  const cart = setQty(setQty([], reg, 1), chart, 1);
  const out = refresh(cart, [{ ...reg, pricePaise: 9500 }]);
  assert.equal(out[0].pricePaise, 9500);
  assert.deepEqual(out[1], cart[1]);
});

test("totals", () => {
  const cart = setQty(setQty([], reg, 2), chart, 3);
  assert.deepEqual(totals(cart), { count: 5, paise: 21000 });
});

test("canSend", () => {
  const cart = setQty([], reg, 1);
  assert.equal(canSend([], "pickup", ""), false);
  assert.equal(canSend(cart, "pickup", ""), true);
  assert.equal(canSend(cart, "delivery", "   \n "), false);
  assert.equal(canSend(cart, "delivery", "House 12"), true);
});

const cart = setQty(setQty([], reg, 2), chart, 3);
const base = { shop: "Pooja Book Dipo", lang: "en", mode: "delivery", address: "House 12, Lane 3, near Army Public School", name: "Rahul" };

test("orderText english delivery", () => {
  assert.equal(
    orderText(cart, base),
    "Hi Pooja Book Dipo, I'd like to order:\n• 2 × Long Register 200 Pages — ₹180\n• 3 × Chart Paper (per sheet) — ₹30\nTotal: ₹210\n🛵 Delivery to: House 12, Lane 3, near Army Public School\n— Rahul",
  );
});

test("orderText pickup, blank name", () => {
  assert.equal(
    orderText(cart, { ...base, mode: "pickup", name: "  " }),
    "Hi Pooja Book Dipo, I'd like to order:\n• 2 × Long Register 200 Pages — ₹180\n• 3 × Chart Paper (per sheet) — ₹30\nTotal: ₹210\n🏪 I'll pick it up from the shop",
  );
});

test("orderText hindi pickup", () => {
  assert.equal(
    orderText(cart, { ...base, lang: "hi", mode: "pickup" }),
    "नमस्ते Pooja Book Dipo, मुझे यह ऑर्डर करना है:\n• 2 × Long Register 200 Pages — ₹180\n• 3 × Chart Paper (per sheet) — ₹30\nकुल: ₹210\n🏪 दुकान से ले जाएँगे\n— Rahul",
  );
});

test("orderText hindi delivery", () => {
  assert.ok(orderText(cart, { ...base, lang: "hi" }).includes("\n🛵 डिलीवरी का पता: House 12, Lane 3"));
});

test("orderText collapses newlines in address", () => {
  const t = orderText(cart, { ...base, address: " House 12\nLane 3 \n" });
  assert.ok(t.includes("🛵 Delivery to: House 12, Lane 3\n"));
});

test("orderText cuts long address", () => {
  const t = orderText(cart, { ...base, address: "x".repeat(300) });
  assert.ok(t.includes("Delivery to: " + "x".repeat(200) + "\n"));
});

test("waHref", () => {
  assert.equal(waHref("911", "नमस्ते & hi"), "https://wa.me/911?text=" + encodeURIComponent("नमस्ते & hi"));
  assert.ok(waHref("911", "a&b").endsWith("a%26b"));
});

test("pushOrder", () => {
  let o = [];
  for (let i = 0; i < 21; i++) o = pushOrder(o, { i });
  assert.equal(o.length, MAX_ORDERS);
  assert.equal(o[0].i, 20);
});

test("emoji address cut at the limit still encodes", () => {
  const t = orderText(cart, { ...base, address: "🏠".repeat(150), name: "🏠".repeat(100) });
  assert.ok(t.includes("Delivery to: " + "🏠".repeat(150) + "\n"));
  assert.ok(t.endsWith("— " + "🏠".repeat(60)));
  assert.doesNotThrow(() => waHref("911", t));
  const odd = orderText(cart, { ...base, address: "a" + "🏠".repeat(150) });
  assert.doesNotThrow(() => waHref("911", odd));
});

test("carouselNeedsControls: only several slides without reduced motion", () => {
  assert.equal(carouselNeedsControls(1, false), false);
  assert.equal(carouselNeedsControls(2, false), true);
  assert.equal(carouselNeedsControls(3, true), false);
  assert.equal(carouselNeedsControls(0, false), false);
});
