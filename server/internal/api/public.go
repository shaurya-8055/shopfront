package api

import (
	_ "embed"
	"fmt"
	"html/template"
	"log/slog"
	"maps"
	"net/http"
	"net/url"
	"slices"
	"strconv"
	"strings"
	"unicode"

	"github.com/shaurya-8055/shopfront/server/internal/store"
)

//go:embed publicpage.html
var publicPageSrc string

var publicTmpl = template.Must(template.New("public").Funcs(template.FuncMap{"asset": assetURL}).Parse(publicPageSrc))

// publicLimit rate-limits the public catalogue per client IP, on its own bucket so browsing never
// uses up the sign-in limiter.
func (a *app) publicLimit(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if !a.publicLim.allow(clientIP(r)) {
			tooMany(w)
			return
		}
		next(w, r)
	}
}

func (a *app) robots(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Content-Type", "text/plain; charset=utf-8")
	_, _ = w.Write([]byte("User-agent: *\nAllow: /\n"))
}

// rupees formats paise as "₹70" or "₹12.50".
func rupees(paise int64) string {
	if paise%100 == 0 {
		return fmt.Sprintf("₹%d", paise/100)
	}
	return fmt.Sprintf("₹%d.%02d", paise/100, paise%100)
}

var unitEN = map[string]string{"METRE": "/ metre", "SHEET": "/ sheet", "PACK": "/ pack", "DOZEN": "/ dozen", "KG": "/ kg"}
var unitHI = map[string]string{"METRE": "/ मीटर", "SHEET": "/ शीट", "PACK": "/ पैक", "DOZEN": "/ दर्जन", "KG": "/ किलो"}

func unitSuffix(unit string, hindi bool) string {
	if hindi {
		return unitHI[unit]
	}
	return unitEN[unit]
}

func waLink(number, text string) string {
	if number == "" {
		return ""
	}
	return "https://wa.me/" + number + "?text=" + url.QueryEscape(text)
}

func askText(name string, pricePaise int64, hindi bool) string {
	price := ""
	if pricePaise > 0 {
		price = " (" + rupees(pricePaise) + ")"
	}
	if hindi {
		return "नमस्ते, क्या आपके पास " + name + price + " है?"
	}
	return "Hi, do you have " + name + price + "?"
}

// categoryIcon picks a 3D icon from the English category name.
func categoryIcon(nameEN string) string {
	if ic := matchIcon(nameEN, iconRules); ic != "" {
		return ic
	}
	return "memo"
}

// productIcon is the placeholder for a product without a photo: an icon for what its name says it is
// (so a pen and a ruler in the same category look different), else its category's icon.
func productIcon(nameEN, categoryIcon string) string {
	if ic := matchIcon(nameEN, productIconRules); ic != "" {
		return ic
	}
	return categoryIcon
}

// matchIcon: a word of name matches a keyword it starts with; the first rule wins; "" if none.
func matchIcon(name string, rules []iconRule) string {
	words := strings.FieldsFunc(strings.ToLower(name), func(r rune) bool { return !unicode.IsLetter(r) })
	for _, rule := range rules {
		for _, w := range words {
			for _, k := range rule.keys {
				if strings.HasPrefix(w, k) {
					return rule.icon
				}
			}
		}
	}
	return ""
}

type iconRule struct {
	icon string
	keys []string
}

var productIconRules = []iconRule{
	{"pencil", []string{"pencil"}},
	{"set-square", []string{"geometry"}},
	{"ruler", []string{"scale", "ruler"}},
	{"crayon", []string{"crayon", "marker", "highlighter", "sketch"}},
	{"pen", []string{"pen"}},
	{"scissors", []string{"scissor"}},
	{"notepad", []string{"spiral", "notepad"}},
	{"notebook", []string{"notebook", "register", "copy"}},
	{"books", []string{"book"}},
	{"page", []string{"paper", "sheet", "chart"}},
	{"paperclip", []string{"stapler", "pins", "clip"}},
}

var iconRules = []iconRule{
	{"pencil", []string{"pen", "pencil"}},
	{"notebook", []string{"notebook", "register", "copy"}},
	{"books", []string{"book"}},
	{"paperclip", []string{"office", "school", "stapler", "glue"}},
	{"gift", []string{"gift"}},
	{"palette", []string{"art", "craft", "colour", "color", "paint"}},
}

var perEN = map[string]string{"SHEET": "per sheet", "METRE": "per metre", "PACK": "per pack", "DOZEN": "per dozen", "KG": "per kg"}
var perHI = map[string]string{"SHEET": "प्रति शीट", "METRE": "प्रति मीटर", "PACK": "प्रति पैक", "DOZEN": "प्रति दर्जन", "KG": "प्रति किलो"}

func unitPer(unit string, hindi bool) string {
	if hindi {
		return perHI[unit]
	}
	return perEN[unit]
}

// offPercent is the discount below MRP, rounded down; 0 when there is none.
func offPercent(price int64, mrp *int64) int {
	if mrp == nil || price <= 0 || *mrp <= price {
		return 0
	}
	return int((*mrp - price) * 100 / *mrp)
}

// pubLabels are the page's UI strings in one language.
type pubLabels struct {
	Lang, Message, Switch, SwitchLang, All, Search, Go, Ask, AskPrice, More, Directions, NoneFound, NoneYet, OrAsk string
	Tagline, S1Title, S1Sub, S1Btn, S2Title, S2Sub, S2Btn, S3Title, S3Sub, S3Btn                                   string
	Trending, SeeAll, AllProducts, StripText, BookListMsg                                                          string
	NavHome, NavCats, NavOffers, NavOrders, NavProfile                                                             string
	OnOffer, U10, R10to50, O50, Sort, SortRec, SortAsc, SortDesc, Item, Items, Off, ResultsFor, Close              string
}

var labelsEN = pubLabels{
	Lang: "en", Message: "Message us", Switch: "हिंदी", SwitchLang: "hi", All: "All", Search: "Search for pens, notebooks, gifts…",
	Go: "Search", Ask: "Ask on WhatsApp", AskPrice: "Ask for price", More: "More", Directions: "Directions",
	NoneFound: "Nothing found for", NoneYet: "Nothing here yet.", OrAsk: "Ask us on WhatsApp",
	Tagline: "Stationery · Books · Office · Gifts",
	S1Title: "Stationery, Books & Gifts", S1Sub: "All in one place, at the best prices", S1Btn: "Shop now",
	S2Title: "Got a school book list?", S2Sub: "Send a photo, we'll pack the whole list", S2Btn: "Send on WhatsApp",
	S3Title: "We deliver nearby", S3Sub: "Add to cart and order on WhatsApp", S3Btn: "Start shopping",
	Trending: "Trending this week", SeeAll: "See all", AllProducts: "All products",
	StripText: "Send a photo on WhatsApp and we'll pack the whole list for you.", BookListMsg: "Hi, here is my school book list:",
	NavHome: "Home", NavCats: "Categories", NavOffers: "Offers", NavOrders: "Orders", NavProfile: "Profile",
	OnOffer: "On offer", U10: "Under ₹10", R10to50: "₹10 – ₹50", O50: "Above ₹50",
	Sort: "Sort", SortRec: "Recommended", SortAsc: "Price: low to high", SortDesc: "Price: high to low",
	Item: "%d item", Items: "%d items", Off: "%d%% OFF", ResultsFor: "Results for", Close: "Close",
}

var labelsHI = pubLabels{
	Lang: "hi", Message: "संदेश भेजें", Switch: "English", SwitchLang: "en", All: "सभी", Search: "पेन, कॉपी, गिफ़्ट खोजें…",
	Go: "खोजें", Ask: "WhatsApp पर पूछें", AskPrice: "दाम पूछें", More: "और देखें", Directions: "रास्ता",
	NoneFound: "कुछ नहीं मिला:", NoneYet: "यहाँ अभी कुछ नहीं है।", OrAsk: "WhatsApp पर हमसे पूछें",
	Tagline: "स्टेशनरी · किताबें · ऑफ़िस · गिफ़्ट",
	S1Title: "स्टेशनरी, किताबें और गिफ़्ट", S1Sub: "सब एक जगह, सही दाम पर", S1Btn: "देखें",
	S2Title: "स्कूल की किताबों की लिस्ट है?", S2Sub: "फ़ोटो भेजें, पूरी लिस्ट हम तैयार करेंगे", S2Btn: "WhatsApp पर भेजें",
	S3Title: "आस-पास डिलीवरी", S3Sub: "कार्ट में डालें, WhatsApp पर ऑर्डर करें", S3Btn: "ख़रीदारी शुरू करें",
	Trending: "इस हफ़्ते के ख़ास", SeeAll: "सभी देखें", AllProducts: "सारा सामान",
	StripText: "WhatsApp पर फ़ोटो भेजें, हम पूरी लिस्ट पैक कर देंगे।", BookListMsg: "नमस्ते, यह मेरी स्कूल की किताबों की लिस्ट है:",
	NavHome: "होम", NavCats: "श्रेणियाँ", NavOffers: "ऑफ़र", NavOrders: "ऑर्डर", NavProfile: "प्रोफ़ाइल",
	OnOffer: "ऑफ़र पर", U10: "₹10 से कम", R10to50: "₹10 – ₹50", O50: "₹50 से ऊपर",
	Sort: "छाँटें", SortRec: "सुझाए गए", SortAsc: "दाम: कम से ज़्यादा", SortDesc: "दाम: ज़्यादा से कम",
	Item: "%d सामान", Items: "%d सामान", Off: "%d%% छूट", ResultsFor: "खोज:", Close: "बंद करें",
}

// jsEN/jsHI are the script's labels, sent as the #i18n JSON.
var jsEN = map[string]string{
	"cart": "Your cart", "viewCart": "View cart", "items": "Items", "total": "Total",
	"pickup": "Pickup", "delivery": "Delivery", "address": "Delivery address", "name": "Your name (optional)",
	"noPay": "No online payment. We'll confirm on WhatsApp and keep it ready.", "deliveryNote": "Delivery charge, if any, confirmed on WhatsApp.",
	"preview": "The message we receive", "send": "Send order on WhatsApp", "empty": "Your cart is empty", "add": "Add to cart",
	"orders": "My orders", "opened": "Opened in WhatsApp", "again": "Order again", "noOrders": "No orders yet", "ordersHint": "Orders sent from this phone.",
	"profile": "Profile", "yourName": "Your name", "saved": "Saved only on this phone.", "language": "Language",
	"shop": "The shop", "call": "Call", "directions": "Directions", "less": "Remove one", "more": "Add one",
	"needAddress": "Add your delivery address to send the order.",
}

var jsHI = map[string]string{
	"cart": "आपका कार्ट", "viewCart": "कार्ट देखें", "items": "सामान", "total": "कुल",
	"pickup": "दुकान से लें", "delivery": "डिलीवरी", "address": "डिलीवरी का पता", "name": "आपका नाम (ज़रूरी नहीं)",
	"noPay": "ऑनलाइन पेमेंट नहीं। हम WhatsApp पर पक्का करके सामान तैयार रखेंगे।", "deliveryNote": "डिलीवरी चार्ज, अगर हो, WhatsApp पर बताएँगे।",
	"preview": "हमें यह संदेश मिलेगा", "send": "WhatsApp पर ऑर्डर भेजें", "empty": "आपका कार्ट ख़ाली है", "add": "कार्ट में डालें",
	"orders": "मेरे ऑर्डर", "opened": "WhatsApp में खोला गया", "again": "फिर से ऑर्डर करें", "noOrders": "अभी कोई ऑर्डर नहीं", "ordersHint": "इस फ़ोन से भेजे गए ऑर्डर।",
	"profile": "प्रोफ़ाइल", "yourName": "आपका नाम", "saved": "सिर्फ़ इसी फ़ोन में सेव होता है।", "language": "भाषा",
	"shop": "दुकान", "call": "कॉल करें", "directions": "रास्ता", "less": "एक कम करें", "more": "एक और डालें",
	"needAddress": "ऑर्डर भेजने के लिए डिलीवरी का पता लिखें।",
}

type pubLink struct {
	Label, Href, Icon, Count string
	On                       bool
}

type pubItem struct {
	ID, Name, Price, Suffix, Pack, MRP, WA, Off string
	Tiles, Orderable                            bool
	PricePaise                                  int64
	Unit, Thumb, Medium, Icon                   string
	L                                           *pubLabels
}

type pubView struct {
	L                                       pubLabels
	Shop, Title, Canonical, Q, Cat, F, Sort string
	NoIndex, HasMore, Hindi, Home           bool
	HomeHref, OfferHref, AllHref            string
	Tiles, Cats, Chips                      []pubLink
	AllCount                                string
	HeroTitle, HeroSub, HeroIcon            string
	Trending, Items                         []pubItem
	MoreHref, SwitchHref, MsgWA, BookWA     string
	WhatsApp, Maps                          string
	I18n                                    map[string]string
}

// pubParams are the page's query parameters; href keeps them in url.Values' (sorted) order.
type pubParams struct {
	Cat, Q, F, Sort string
	Page            int
	Hindi           bool
}

func (p pubParams) href() string {
	v := url.Values{}
	for k, s := range map[string]string{"c": p.Cat, "q": p.Q, "f": p.F, "sort": p.Sort} {
		if s != "" {
			v.Set(k, s)
		}
	}
	if p.Page > 1 {
		v.Set("page", strconv.Itoa(p.Page))
	}
	if p.Hindi {
		v.Set("lang", "hi")
	}
	if len(v) == 0 {
		return "/"
	}
	return "/?" + v.Encode()
}

func (a *app) publicPage(w http.ResponseWriter, r *http.Request) {
	qs := r.URL.Query()
	p := pubParams{Cat: qs.Get("c"), Q: qs.Get("q"), F: qs.Get("f"), Sort: qs.Get("sort"), Hindi: qs.Get("lang") == "hi"}
	var err error
	if p.Page, err = strconv.Atoi(qs.Get("page")); err != nil || p.Page < 1 {
		p.Page = 1
	}
	L := labelsEN
	if p.Hindi {
		L = labelsHI
	}
	chips := []struct{ f, label string }{{"offer", L.OnOffer}, {"u10", L.U10}, {"10to50", L.R10to50}, {"o50", L.O50}}
	if !slices.ContainsFunc(chips, func(c struct{ f, label string }) bool { return c.f == p.F }) {
		p.F = "" // unknown values render like none
	}
	if p.Sort != "price_asc" && p.Sort != "price_desc" {
		p.Sort = ""
	}
	res, err := a.d.Store.PublicCatalog(r.Context(), store.PublicQuery{CategoryID: p.Cat, Search: p.Q, Page: p.Page, Filter: p.F, Sort: p.Sort})
	if err != nil {
		storeErr(w, err)
		return
	}
	cfg := a.d.Config
	pick := func(en string, hi *string) string {
		if p.Hindi && hi != nil && *hi != "" {
			return *hi
		}
		return en
	}
	items := func(n int) string {
		if n == 1 {
			return fmt.Sprintf(L.Item, n)
		}
		return fmt.Sprintf(L.Items, n)
	}
	at := func(mut func(*pubParams)) string { q := pubParams{Hindi: p.Hindi}; mut(&q); return q.href() }
	v := pubView{L: L, Hindi: p.Hindi, Shop: cfg.ShopName, Title: cfg.ShopName, Q: p.Q, Cat: p.Cat, F: p.F, Sort: p.Sort,
		WhatsApp: cfg.ShopWhatsApp, Maps: cfg.ShopMapsURL, HasMore: res.HasMore,
		Home:     p.Cat == "" && p.Q == "" && p.F == "" && p.Sort == "" && p.Page == 1,
		NoIndex:  p.Q != "" || p.Page > 1 || p.F != "" || p.Sort != "",
		HomeHref: at(func(*pubParams) {}), OfferHref: at(func(q *pubParams) { q.F = "offer" }),
		BookWA: waLink(cfg.ShopWhatsApp, L.BookListMsg), HeroTitle: L.AllProducts, HeroIcon: "backpack"}
	v.AllHref = v.HomeHref + "#all"
	catKnown, total := p.Cat == "", 0
	for _, c := range res.Categories {
		catKnown = catKnown || c.ID == p.Cat
		total += c.Count
		name, icon := pick(c.NameEN, c.NameHI), categoryIcon(c.NameEN)
		cat := c.ID
		v.Cats = append(v.Cats, pubLink{Label: name, Href: at(func(q *pubParams) { q.Cat = cat }), Icon: icon,
			Count: items(c.Count), On: c.ID == p.Cat})
		if c.ID == p.Cat {
			v.Title += " – " + name
			v.HeroTitle, v.HeroSub, v.HeroIcon = name, items(c.Count), icon
		}
	}
	v.AllCount = items(total)
	v.Tiles = append(append([]pubLink{{Label: L.All, Href: v.AllHref}}, v.Cats...), pubLink{Label: L.OnOffer, Href: v.OfferHref, Icon: "label"})
	if p.Cat == "" {
		v.HeroSub = items(res.Total)
	}
	if p.F != "" {
		v.HeroSub = items(res.Matching)
	}
	allChip := L.All
	if p.Q == "" {
		allChip += " (" + strconv.Itoa(res.Total) + ")"
	}
	v.Chips = append(v.Chips, pubLink{Label: allChip, Href: at(func(q *pubParams) { *q = p; q.F, q.Page = "", 1 }), On: p.F == ""})
	for _, c := range chips {
		if c.f == p.F && p.Cat == "" {
			v.HeroTitle, v.HeroIcon = c.label, "label"
		}
		f := c.f
		v.Chips = append(v.Chips, pubLink{Label: c.label, Href: at(func(q *pubParams) { *q = p; q.F, q.Page = f, 1 }), On: c.f == p.F})
	}
	if p.Q != "" {
		v.HeroTitle, v.HeroSub, v.HeroIcon = L.ResultsFor, "“"+p.Q+"”", "open-book"
	}
	if !catKnown {
		v.NoIndex = true
	} else if !v.NoIndex {
		v.Canonical = cfg.PublicBaseURL + pubParams{Cat: p.Cat}.href()
	}
	sw := p
	sw.Hindi = !p.Hindi
	v.SwitchHref = sw.href()
	if p.Hindi {
		v.MsgWA = waLink(cfg.ShopWhatsApp, "नमस्ते, मुझे चाहिए: "+p.Q)
	} else {
		v.MsgWA = waLink(cfg.ShopWhatsApp, "Hi, I'm looking for "+p.Q)
	}
	more := p
	more.Page++
	v.MoreHref = more.href()
	v.I18n = map[string]string{"wa": cfg.ShopWhatsApp, "maps": cfg.ShopMapsURL, "switchHref": v.SwitchHref,
		"close": L.Close, "item": L.Item, "itemsN": L.Items}
	maps.Copy(v.I18n, map[bool]map[string]string{false: jsEN, true: jsHI}[p.Hindi])

	icons := map[string]string{}
	for _, c := range res.Categories {
		icons[c.ID] = categoryIcon(c.NameEN)
	}
	item := func(pr store.PublicProduct) pubItem {
		name := pick(pr.NameEN, pr.NameHI)
		it := pubItem{L: &v.L, ID: pr.ID, Name: name, Tiles: pr.DisplayStyle == "TILES", PricePaise: pr.PricePaise, Unit: unitPer(pr.Unit, p.Hindi),
			Icon: productIcon(pr.NameEN, icons[pr.CategoryID]), WA: waLink(cfg.ShopWhatsApp, askText(name, pr.PricePaise, p.Hindi)),
			Orderable: pr.PricePaise > 0 && cfg.ShopWhatsApp != ""}
		if pr.PricePaise > 0 {
			it.Price, it.Suffix = rupees(pr.PricePaise), unitSuffix(pr.Unit, p.Hindi)
			if off := offPercent(pr.PricePaise, pr.MrpPaise); off > 0 {
				it.MRP, it.Off = rupees(*pr.MrpPaise), fmt.Sprintf(L.Off, off)
			}
		}
		if pr.PackSize != nil {
			it.Pack = *pr.PackSize
		}
		if pr.ShaThumb != nil {
			it.Thumb = *pr.ShaThumb
		}
		if pr.ShaMedium != nil {
			it.Medium = *pr.ShaMedium
		}
		return it
	}
	for _, pr := range res.Products {
		v.Items = append(v.Items, item(pr))
	}
	// Home uses the default order, featured first: when the first product isn't featured, none is, so skip the query.
	if v.Home && len(res.Products) > 0 && res.Products[0].IsFeatured {
		feat, err := a.d.Store.PublicFeatured(r.Context(), 12)
		if err != nil {
			storeErr(w, err)
			return
		}
		for _, pr := range feat {
			it := item(pr)
			it.Tiles = true // the Trending row is always cards
			v.Trending = append(v.Trending, it)
		}
	}
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	w.Header().Set("Cache-Control", "public, max-age=60")
	if err := publicTmpl.Execute(w, v); err != nil {
		slog.Error("render public page", "err", err)
	}
}
