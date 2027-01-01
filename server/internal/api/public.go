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

// giftRank orders the categories the page leads with: gifts, bottles, lunch boxes; 0 for the rest.
func giftRank(icon string) int { return map[string]int{"gift": 3, "cup-straw": 2, "bento": 1}[icon] }

func isGiftIcon(icon string) bool { return giftRank(icon) > 0 }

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
	{"cup-straw", []string{"bottle", "flask", "sipper"}},
	{"bento", []string{"lunch", "tiffin"}},
	{"gift", []string{"gift"}},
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
	{"cup-straw", []string{"bottle", "flask", "sipper"}},
	{"bento", []string{"lunch", "tiffin"}},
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
	Trending, SeeAll, AllProducts, BookListMsg, ShopByBrand, MoreIn, Pause, Play, NotFound                         string
	NavHome, NavCats, NavOffers, NavOrders, NavProfile                                                             string
	ShopByCat, Trust1, Trust1Sub, Trust2, Trust2Sub, Trust3, Trust3Sub, FootShop, FootHelp, FootAbout, BookList    string
	OnOffer, U10, R10to50, O50, Sort, SortRec, SortAsc, SortDesc, Item, Items, Off, ResultsFor, Close              string
}

var labelsEN = pubLabels{
	Lang: "en", Message: "Message us", Switch: "हिंदी", SwitchLang: "hi", All: "All", Search: "Search pens, bottles, gifts…",
	Go: "Search", Ask: "Ask on WhatsApp", AskPrice: "Ask for price", More: "More", Directions: "Directions",
	NoneFound: "Nothing found for", NoneYet: "Nothing here yet.", OrAsk: "Ask us on WhatsApp",
	Tagline: "Gifts · Stationery · Books · Office",
	S1Title: "Gifts for every occasion", S1Sub: "Bottles, lunch boxes and gift sets from Milton, Pratap and more", S1Btn: "Shop gifts",
	S2Title: "Got a school book list?", S2Sub: "Send a photo, we'll pack the whole list", S2Btn: "Send on WhatsApp",
	S3Title: "We deliver nearby", S3Sub: "Add to cart and order on WhatsApp", S3Btn: "Start shopping",
	Trending: "Trending this week", SeeAll: "See all", AllProducts: "All products", BookListMsg: "Hi, here is my school book list:",
	ShopByBrand: "Shop by brand", MoreIn: "More in %s", Pause: "Pause banners", Play: "Play banners",
	NavHome: "Home", NavCats: "Categories", NavOffers: "Offers", NavOrders: "Orders", NavProfile: "Profile",
	ShopByCat: "Shop by category", Trust1: "Order on WhatsApp", Trust1Sub: "Add to cart and send it. We confirm every order.",
	Trust2: "Pick up or delivery", Trust2Sub: "Collect from the shop or get it delivered nearby.", Trust3: "No online payment",
	Trust3Sub: "Pay at the shop once your order is ready.", FootShop: "Shop", FootHelp: "Need help?", FootAbout: "Gifts, bottles, lunch boxes, stationery and books.",
	BookList: "Send your school book list",
	OnOffer:  "On offer", U10: "Under ₹10", R10to50: "₹10 – ₹50", O50: "Above ₹50",
	Sort: "Sort", SortRec: "Recommended", SortAsc: "Price: low to high", SortDesc: "Price: high to low",
	Item: "%d item", Items: "%d items", Off: "%d%% OFF", ResultsFor: "Results for", Close: "Close", NotFound: "Not found",
}

var labelsHI = pubLabels{
	Lang: "hi", Message: "संदेश भेजें", Switch: "English", SwitchLang: "en", All: "सभी", Search: "पेन, बोतल, गिफ्ट खोजें…",
	Go: "खोजें", Ask: "WhatsApp पर पूछें", AskPrice: "दाम पूछें", More: "और देखें", Directions: "रास्ता",
	NoneFound: "कुछ नहीं मिला:", NoneYet: "यहाँ अभी कुछ नहीं है।", OrAsk: "WhatsApp पर हमसे पूछें",
	Tagline: "गिफ़्ट · स्टेशनरी · किताबें · ऑफ़िस",
	S1Title: "हर मौक़े के लिए गिफ़्ट", S1Sub: "Milton, Pratap और दूसरे ब्रांड की बोतलें, लंच बॉक्स और गिफ़्ट सेट", S1Btn: "गिफ़्ट देखें",
	S2Title: "स्कूल की किताबों की लिस्ट है?", S2Sub: "फ़ोटो भेजें, पूरी लिस्ट हम तैयार करेंगे", S2Btn: "WhatsApp पर भेजें",
	S3Title: "आस-पास डिलीवरी", S3Sub: "कार्ट में डालें, WhatsApp पर ऑर्डर करें", S3Btn: "ख़रीदारी शुरू करें",
	Trending: "इस हफ़्ते के ख़ास", SeeAll: "सभी देखें", AllProducts: "सारा सामान", BookListMsg: "नमस्ते, यह मेरी स्कूल की किताबों की लिस्ट है:",
	ShopByBrand: "ब्रांड से खरीदें", MoreIn: "%s में और", Pause: "बैनर रोकें", Play: "बैनर चलाएँ",
	NavHome: "होम", NavCats: "श्रेणियाँ", NavOffers: "ऑफ़र", NavOrders: "ऑर्डर", NavProfile: "प्रोफ़ाइल",
	ShopByCat: "श्रेणी से खरीदें", Trust1: "WhatsApp पर ऑर्डर", Trust1Sub: "कार्ट में डालें और भेजें। हर ऑर्डर हम पक्का करते हैं।",
	Trust2: "दुकान से लें या डिलीवरी", Trust2Sub: "दुकान से ले जाएँ या आस-पास डिलीवरी पाएँ।", Trust3: "ऑनलाइन पेमेंट नहीं",
	Trust3Sub: "ऑर्डर तैयार होने पर दुकान पर पेमेंट करें।", FootShop: "ख़रीदारी", FootHelp: "मदद चाहिए?", FootAbout: "गिफ़्ट, बोतलें, लंच बॉक्स, स्टेशनरी और किताबें।",
	BookList: "स्कूल की किताबों की लिस्ट भेजें",
	OnOffer:  "ऑफ़र पर", U10: "₹10 से कम", R10to50: "₹10 – ₹50", O50: "₹50 से ऊपर",
	Sort: "छाँटें", SortRec: "सुझाए गए", SortAsc: "दाम: कम से ज़्यादा", SortDesc: "दाम: ज़्यादा से कम",
	Item: "%d सामान", Items: "%d सामान", Off: "%d%% छूट", ResultsFor: "खोज:", Close: "बंद करें", NotFound: "नहीं मिला",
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
	"needAddress": "Add your delivery address to send the order.", "pause": "Pause banners", "addBtn": "+ Add",
}

var jsHI = map[string]string{
	"cart": "आपका कार्ट", "viewCart": "कार्ट देखें", "items": "सामान", "total": "कुल",
	"pickup": "दुकान से लें", "delivery": "डिलीवरी", "address": "डिलीवरी का पता", "name": "आपका नाम (ज़रूरी नहीं)",
	"noPay": "ऑनलाइन पेमेंट नहीं। हम WhatsApp पर पक्का करके सामान तैयार रखेंगे।", "deliveryNote": "डिलीवरी चार्ज, अगर हो, WhatsApp पर बताएँगे।",
	"preview": "हमें यह संदेश मिलेगा", "send": "WhatsApp पर ऑर्डर भेजें", "empty": "आपका कार्ट ख़ाली है", "add": "कार्ट में डालें",
	"orders": "मेरे ऑर्डर", "opened": "WhatsApp में खोला गया", "again": "फिर से ऑर्डर करें", "noOrders": "अभी कोई ऑर्डर नहीं", "ordersHint": "इस फ़ोन से भेजे गए ऑर्डर।",
	"profile": "प्रोफ़ाइल", "yourName": "आपका नाम", "saved": "सिर्फ़ इसी फ़ोन में सेव होता है।", "language": "भाषा",
	"shop": "दुकान", "call": "कॉल करें", "directions": "रास्ता", "less": "एक कम करें", "more": "एक और डालें",
	"needAddress": "ऑर्डर भेजने के लिए डिलीवरी का पता लिखें।", "pause": "बैनर रोकें", "addBtn": "+ जोड़ें",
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

type pubShelf struct {
	Label, Count, Href string
	Items              []pubItem
}

type pubPoster struct {
	Src, Alt, Href string // Href "" = no link
	Eager          bool
}

// shopBrands are the "Shop by brand" chips, in this order; a chip shows only when a product matches.
// ponytail: fixed list; a table editable from the app if brands change often
var shopBrands = []string{"Milton", "Pratap", "Imperial", "Joyful", "Cello", "Camlin", "Classmate", "Reynolds", "Natraj", "Apsara", "Faber-Castell", "Kangaro", "Fevicol", "Navneet"}

type pubView struct {
	L                                       pubLabels
	Shop, Title, Canonical, Q, Cat, F, Sort string
	NoIndex, HasMore, Hindi, Home, All      bool
	Product, ShowStockSlides                bool
	Slides                                  int
	HomeHref, OfferHref, AllHref, GiftHref  string
	Tiles, Cats, Chips, Brands              []pubLink
	AllCount                                string
	HeroTitle, HeroSub, HeroIcon            string
	Trending, Items                         []pubItem
	Shelves                                 []pubShelf
	Posters                                 []pubPoster
	MoreHref, SwitchHref, MsgWA, BookWA     string
	WhatsApp, Maps                          string
	I18n                                    map[string]string
}

// pubParams are the page's query parameters; href keeps them in url.Values' (sorted) order.
type pubParams struct {
	Cat, Q, F, Sort, P string
	Page               int
	All, Hindi         bool
}

func (p pubParams) href() string {
	v := url.Values{}
	for k, s := range map[string]string{"c": p.Cat, "q": p.Q, "f": p.F, "sort": p.Sort} {
		if s != "" && p.P == "" {
			v.Set(k, s)
		}
	}
	if p.P != "" {
		v.Set("p", p.P)
	} else if p.All {
		v.Set("all", "1")
	}
	if p.Page > 1 && p.P == "" {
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
	p := pubParams{Cat: qs.Get("c"), Q: qs.Get("q"), F: qs.Get("f"), Sort: qs.Get("sort"), P: qs.Get("p"), All: qs.Get("all") == "1", Hindi: qs.Get("lang") == "hi"}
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
	if p.P != "" {
		p = pubParams{P: p.P, Page: 1, Hindi: p.Hindi} // a product page ignores the list parameters
	}
	home := p == pubParams{Page: 1, Hindi: p.Hindi}
	p.All = !home && p.Cat == "" && p.P == "" // every list without a category is the All view; its links keep all=1
	ctx := r.Context()
	res, err := a.d.Store.PublicCatalog(ctx, store.PublicQuery{CategoryID: p.Cat, Search: p.Q, Page: p.Page, Filter: p.F, Sort: p.Sort, ProductID: p.P, NoProducts: home})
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
		Home: home, All: p.All, Product: p.P != "",
		NoIndex:  p.Q != "" || p.Page > 1 || p.F != "" || p.Sort != "" || (p.P != "" && len(res.Products) == 0),
		HomeHref: at(func(*pubParams) {}), OfferHref: at(func(q *pubParams) { q.F = "offer" }),
		BookWA: waLink(cfg.ShopWhatsApp, L.BookListMsg), HeroTitle: L.AllProducts, HeroIcon: "backpack"}
	v.AllHref = at(func(q *pubParams) { q.All = true })
	v.GiftHref = v.AllHref
	// Gifts lead: gifts, then bottles, then lunch boxes; the rest keep the owner's order.
	slices.SortStableFunc(res.Categories, func(x, y store.PublicCategory) int {
		return giftRank(categoryIcon(y.NameEN)) - giftRank(categoryIcon(x.NameEN))
	})
	giftSet := false
	catKnown, total := p.Cat == "", 0
	for _, c := range res.Categories {
		catKnown = catKnown || c.ID == p.Cat
		total += c.Count
		name, icon := pick(c.NameEN, c.NameHI), categoryIcon(c.NameEN)
		cat := c.ID
		v.Cats = append(v.Cats, pubLink{Label: name, Href: at(func(q *pubParams) { q.Cat = cat }), Icon: icon,
			Count: items(c.Count), On: c.ID == p.Cat})
		if !giftSet && isGiftIcon(icon) {
			v.GiftHref, giftSet = v.Cats[len(v.Cats)-1].Href, true
		}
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
		v.Canonical = cfg.PublicBaseURL + pubParams{Cat: p.Cat, P: p.P, All: p.All}.href()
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
	cards := func(prs []store.PublicProduct, skip string, limit int) []pubItem { // shelves are always cards
		var out []pubItem
		for _, pr := range prs {
			if pr.ID != skip && len(out) < limit {
				it := item(pr)
				it.Tiles = true
				out = append(out, it)
			}
		}
		return out
	}
	for _, pr := range res.Products { // none on home
		v.Items = append(v.Items, item(pr))
	}
	if v.Product {
		v.HeroSub = ""
		if len(res.Products) == 1 {
			pr := res.Products[0]
			v.Items[0].Tiles = true // the product as one large card
			v.Title += " – " + v.Items[0].Name
			v.HeroTitle, v.HeroIcon = v.Items[0].Name, v.Items[0].Icon
			shelves, err := a.d.Store.PublicShelves(ctx, 9)
			if err != nil {
				storeErr(w, err)
				return
			}
			for i, c := range res.Categories {
				if c.ID != pr.CategoryID {
					continue
				}
				v.HeroSub = v.Cats[i].Label
				if more := cards(shelves[c.ID], pr.ID, 8); len(more) > 0 {
					v.Shelves = []pubShelf{{Label: fmt.Sprintf(L.MoreIn, v.Cats[i].Label), Href: v.Cats[i].Href, Items: more}}
				}
			}
		} else {
			v.HeroTitle = L.NotFound
		}
	}
	if v.Home {
		banners, err := a.d.Store.PublicBanners(ctx)
		if err != nil {
			storeErr(w, err)
			return
		}
		for i, b := range banners {
			po := pubPoster{Src: "/media/" + b.Sha + ".webp", Alt: b.Title, Eager: i == 0}
			if l, err := url.ParseQuery(strings.TrimPrefix(b.Href, "?")); err == nil && (l.Get("c") != "" || l.Get("p") != "") {
				po.Href = at(func(q *pubParams) { q.Cat, q.P = l.Get("c"), l.Get("p") })
				if po.Alt == "" { // the link needs a name
					po.Alt = pick(b.Name, b.NameHI)
				}
			}
			v.Posters = append(v.Posters, po)
		}
		v.ShowStockSlides = len(v.Posters) == 0
		v.Slides = len(v.Posters) // the template's slides: posters, S1 without posters, then S2 (+ S3) with WhatsApp
		if v.ShowStockSlides {
			v.Slides++
		}
		if cfg.ShopWhatsApp != "" {
			v.Slides++
			if v.ShowStockSlides {
				v.Slides++
			}
		}
		counts, err := a.d.Store.PublicBrandCounts(ctx, shopBrands)
		if err != nil {
			storeErr(w, err)
			return
		}
		for _, b := range shopBrands {
			if counts[b] > 0 {
				v.Brands = append(v.Brands, pubLink{Label: b, Href: at(func(q *pubParams) { q.Q = b })})
			}
		}
		shelves, err := a.d.Store.PublicShelves(ctx, 8)
		if err != nil {
			storeErr(w, err)
			return
		}
		featured := false
		for i, c := range res.Categories {
			if prs := shelves[c.ID]; len(prs) > 0 {
				featured = featured || prs[0].IsFeatured // featured first: a shelf without one first has none
				v.Shelves = append(v.Shelves, pubShelf{Label: v.Cats[i].Label, Count: v.Cats[i].Count, Href: v.Cats[i].Href, Items: cards(prs, "", 8)})
			}
		}
		if featured {
			feat, err := a.d.Store.PublicFeatured(ctx, 12)
			if err != nil {
				storeErr(w, err)
				return
			}
			v.Trending = cards(feat, "", 12)
		}
	}
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	w.Header().Set("Cache-Control", "public, max-age=60")
	if err := publicTmpl.Execute(w, v); err != nil {
		slog.Error("render public page", "err", err)
	}
}
