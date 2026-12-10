package auth

import "testing"

func TestPINFixture(t *testing.T) {
	got := HashPIN("123456", []byte("shopfront-test-1"))
	want := "pbkdf2-sha256$100000$c2hvcGZyb250LXRlc3QtMQ$ZY/ufcTChXZ1RqlZ5l7xEukhWboguSihTusqBHchGUc"
	if got != want {
		t.Fatalf("got %s want %s", got, want)
	}
}

func TestVerifyPIN(t *testing.T) {
	enc := HashPIN("123456", []byte("shopfront-test-1"))
	if !VerifyPIN("123456", enc) {
		t.Error("right PIN rejected")
	}
	if VerifyPIN("654321", enc) {
		t.Error("wrong PIN accepted")
	}
	for _, bad := range []string{"", "x", "pbkdf2-sha256$1$a$b", "md5$100000$aa$bb", "pbkdf2-sha256$x$aa$bb", "pbkdf2-sha256$100000$!$!"} {
		if VerifyPIN("123456", bad) {
			t.Errorf("malformed %q accepted", bad)
		}
	}
}
