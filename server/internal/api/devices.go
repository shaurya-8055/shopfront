package api

import (
	"encoding/json"
	"net/http"
	"regexp"
	"strings"
	"time"
	"unicode/utf8"
)

var pinRE = regexp.MustCompile(`^[0-9]{6}$`)

func (a *app) createPairingCode(w http.ResponseWriter, r *http.Request) {
	in, _, good := decodeBody[struct {
		Name string `json:"name"`
		PIN  string `json:"pin"`
	}](w, r, "name", "pin")
	if !good {
		return
	}
	in.Name = strings.TrimSpace(in.Name)
	if n := utf8.RuneCountInString(in.Name); n < 1 || n > 60 {
		invalid(w, "name", "Name must be 1 to 60 characters.")
		return
	}
	if !pinRE.MatchString(in.PIN) {
		invalid(w, "pin", "PIN must be exactly 6 digits.")
		return
	}
	code, exp, err := a.d.Store.CreatePairingCode(r.Context(), actorFrom(r).ID, in.Name, in.PIN, a.d.Now())
	if err != nil {
		storeErr(w, err)
		return
	}
	qr, _ := json.Marshal(struct {
		V      int    `json:"v"`
		Server string `json:"server"`
		Code   string `json:"code"`
	}{1, a.d.Config.PublicBaseURL, code})
	writeJSON(w, http.StatusCreated, map[string]any{
		"code": code, "expires_at": exp.UTC().Format(time.RFC3339), "qr_payload": string(qr),
	})
}

func (a *app) redeemPairingCode(w http.ResponseWriter, r *http.Request) {
	in, _, good := decodeBody[struct {
		Code string `json:"code"`
	}](w, r, "code")
	if !good {
		return
	}
	d, err := a.d.Store.RedeemPairingCode(r.Context(), in.Code, a.d.Now())
	if err != nil {
		storeErr(w, err)
		return
	}
	writeJSON(w, http.StatusCreated, map[string]any{
		"device_id": d.ID, "device_token": d.Token, "name": d.Name, "pin_hash": d.PinHash,
	})
}

func (a *app) listDevices(w http.ResponseWriter, r *http.Request) {
	ds, err := a.d.Store.ListDevices(r.Context())
	ok(w, ds, err)
}

func (a *app) revokeDevice(w http.ResponseWriter, r *http.Request) {
	if err := a.d.Store.RevokeDevice(r.Context(), r.PathValue("id"), a.d.Now()); err != nil {
		storeErr(w, err)
		return
	}
	w.WriteHeader(http.StatusNoContent)
}
