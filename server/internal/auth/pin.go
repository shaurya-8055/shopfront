package auth

import (
	"crypto/pbkdf2"
	"crypto/sha256"
	"crypto/subtle"
	"encoding/base64"
	"strconv"
	"strings"
)

const (
	pinPrefix = "pbkdf2-sha256"
	pinIter   = 100_000
)

var b64 = base64.RawStdEncoding

func pinKey(pin string, salt []byte, iter int) []byte {
	k, err := pbkdf2.Key(sha256.New, pin, salt, iter, 32)
	if err != nil {
		panic(err) // only for an unsupported hash or key length; neither is possible here
	}
	return k
}

// HashPIN returns "pbkdf2-sha256$<iter>$<salt>$<hash>" (raw standard base64); the Kotlin app verifies the same format.
func HashPIN(pin string, salt []byte) string {
	return pinPrefix + "$" + strconv.Itoa(pinIter) + "$" + b64.EncodeToString(salt) + "$" + b64.EncodeToString(pinKey(pin, salt, pinIter))
}

// VerifyPIN reports whether pin matches encoded; malformed input is simply false.
func VerifyPIN(pin, encoded string) bool {
	p := strings.Split(encoded, "$")
	if len(p) != 4 || p[0] != pinPrefix {
		return false
	}
	iter, err := strconv.Atoi(p[1])
	if err != nil || iter < 1 || iter > 10_000_000 {
		return false
	}
	salt, err1 := b64.DecodeString(p[2])
	want, err2 := b64.DecodeString(p[3])
	if err1 != nil || err2 != nil || len(want) == 0 {
		return false
	}
	return subtle.ConstantTimeCompare(pinKey(pin, salt, iter), want) == 1
}
