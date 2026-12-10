package store

import (
	"database/sql"
	"embed"
	"fmt"
	"sort"
	"strconv"
	"strings"
)

//go:embed migrations/*.sql
var migrationFS embed.FS

// migrate applies migrations/NNN_*.sql numbered above PRAGMA user_version, in order,
// each in its own transaction that also bumps user_version.
func migrate(db *sql.DB) error {
	var cur int
	if err := db.QueryRow("PRAGMA user_version").Scan(&cur); err != nil {
		return err
	}
	files, err := migrationFS.ReadDir("migrations")
	if err != nil {
		return err
	}
	sort.Slice(files, func(i, j int) bool { return files[i].Name() < files[j].Name() })
	for _, f := range files {
		n, err := strconv.Atoi(strings.SplitN(f.Name(), "_", 2)[0])
		if err != nil {
			return fmt.Errorf("bad migration name %q", f.Name())
		}
		if n <= cur {
			continue
		}
		body, _ := migrationFS.ReadFile("migrations/" + f.Name())
		tx, err := db.Begin()
		if err != nil {
			return err
		}
		// PRAGMA can't take parameters; n is parsed from an embedded filename.
		if _, err := tx.Exec(string(body) + fmt.Sprintf("; PRAGMA user_version = %d", n)); err != nil {
			tx.Rollback()
			return fmt.Errorf("migration %s: %w", f.Name(), err)
		}
		if err := tx.Commit(); err != nil {
			return err
		}
	}
	return nil
}
