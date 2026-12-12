package api

import (
	_ "embed"
	"fmt"
	"html/template"
	"log/slog"
	"net/http"
	"net/url"
	"strconv"

	"github.com/shaurya-8055/shopfront/server/internal/store"
)

//go:embed publicpage.html
var publicPageSrc string

var publicTmpl = template.Must(template.New("public").Parse(publicPageSrc))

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

// pubLabels are the page's UI strings in one language.
type pubLabels struct {
	Lang, Message, Switch, SwitchLang, All, Search, Go, Ask, AskPrice, More, Directions, NoneFound, NoneYet, OrAsk string
}

var labelsEN = pubLabels{"en", "Message us", "हिंदी", "hi", "All", "Search products", "Search", "Ask on WhatsApp", "Ask for price", "More", "Directions", "Nothing found for", "Nothing here yet.", "Ask us on WhatsApp"}
var labelsHI = pubLabels{"hi", "संदेश भेजें", "English", "en", "सभी", "सामान खोजें", "खोजें", "WhatsApp पर पूछें", "दाम पूछें", "और देखें", "रास्ता", "कुछ नहीं मिला:", "यहाँ अभी कुछ नहीं है।", "WhatsApp पर हमसे पूछें"}

type pubTab struct {
	Label, Href string
	Active      bool
}

type pubItem struct {
	Name, Price, Suffix, Pack, MRP, WA string
	Tiles                              bool
	Thumb, Medium                      string
}

type pubView struct {
	L                           pubLabels
	Shop, Title, Canonical, Q   string
	NoIndex, HasMore, Hindi     bool
	Tabs                        []pubTab
	Items                       []pubItem
	MoreHref, SwitchHref, MsgWA string
	WhatsApp, Maps, Cat         string
}

func pubHref(cat, q string, page int, hindi bool) string {
	v := url.Values{}
	if cat != "" {
		v.Set("c", cat)
	}
	if q != "" {
		v.Set("q", q)
	}
	if page > 1 {
		v.Set("page", strconv.Itoa(page))
	}
	if hindi {
		v.Set("lang", "hi")
	}
	if len(v) == 0 {
		return "/"
	}
	return "/?" + v.Encode()
}

func (a *app) publicPage(w http.ResponseWriter, r *http.Request) {
	qs := r.URL.Query()
	cat, q, hindi := qs.Get("c"), qs.Get("q"), qs.Get("lang") == "hi"
	page, err := strconv.Atoi(qs.Get("page"))
	if err != nil || page < 1 {
		page = 1
	}
	res, err := a.d.Store.PublicCatalog(r.Context(), store.PublicQuery{CategoryID: cat, Search: q, Page: page})
	if err != nil {
		storeErr(w, err)
		return
	}
	cfg := a.d.Config
	pick := func(en string, hi *string) string {
		if hindi && hi != nil && *hi != "" {
			return *hi
		}
		return en
	}
	v := pubView{L: labelsEN, Hindi: hindi, Shop: cfg.ShopName, Title: cfg.ShopName, Q: q, Cat: cat,
		WhatsApp: cfg.ShopWhatsApp, Maps: cfg.ShopMapsURL, HasMore: res.HasMore,
		NoIndex: q != "" || page > 1}
	if hindi {
		v.L = labelsHI
	}
	v.Tabs = append(v.Tabs, pubTab{v.L.All, pubHref("", q, 1, hindi), cat == ""})
	catKnown := cat == ""
	for _, c := range res.Categories {
		catKnown = catKnown || c.ID == cat
		name := pick(c.NameEN, c.NameHI)
		v.Tabs = append(v.Tabs, pubTab{name, pubHref(c.ID, q, 1, hindi), cat == c.ID})
		if cat == c.ID {
			v.Title += " – " + name
		}
	}
	if !catKnown {
		v.NoIndex = true
	} else if q == "" && page == 1 {
		v.Canonical = cfg.PublicBaseURL + pubHref(cat, "", 1, false)
	}
	v.SwitchHref = pubHref(cat, q, page, !hindi)
	if hindi {
		v.MsgWA = waLink(cfg.ShopWhatsApp, "नमस्ते, मुझे चाहिए: "+q)
	} else {
		v.MsgWA = waLink(cfg.ShopWhatsApp, "Hi, I'm looking for "+q)
	}
	v.MoreHref = pubHref(cat, q, page+1, hindi)
	for _, p := range res.Products {
		name := pick(p.NameEN, p.NameHI)
		it := pubItem{Name: name, Tiles: p.DisplayStyle == "TILES", WA: waLink(cfg.ShopWhatsApp, askText(name, p.PricePaise, hindi))}
		if p.PricePaise > 0 {
			it.Price, it.Suffix = rupees(p.PricePaise), unitSuffix(p.Unit, hindi)
			if p.MrpPaise != nil && *p.MrpPaise > p.PricePaise {
				it.MRP = rupees(*p.MrpPaise)
			}
		}
		if p.PackSize != nil {
			it.Pack = *p.PackSize
		}
		if p.ShaThumb != nil {
			it.Thumb = *p.ShaThumb
		}
		if p.ShaMedium != nil {
			it.Medium = *p.ShaMedium
		}
		v.Items = append(v.Items, it)
	}
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	w.Header().Set("Cache-Control", "public, max-age=60")
	if err := publicTmpl.Execute(w, v); err != nil {
		slog.Error("render public page", "err", err)
	}
}
