# Deploying the Shopfront server

Target: the Oracle VM `echs-api` (Oracle Linux 9, SELinux Enforcing, `uname -m` = `aarch64`, so `GOARCH=arm64`).
SSH target: `opc@144.24.104.65` (passwordless sudo). Public URL: `https://poojabookdipo.armymedicinesupplier.in`.
This VM also runs a live production app (Node API, Postgres, Redis, ClamAV, Caddy as `echs-caddy.service`). Touch none of it; only add the pieces below.

## First-time install (as `opc`, on the VM)

Build the binary locally (or take the CI artifact) and copy it to the VM:

```bash
cd server && CGO_ENABLED=0 GOOS=linux GOARCH=arm64 go build -trimpath -ldflags "-s -w" -o shopfront ./cmd/shopfront
scp shopfront ../deploy/backup.sh ../deploy/env.example ../deploy/shopfront.service \
    ../deploy/shopfront-backup.service ../deploy/shopfront-backup.timer \
    ../deploy/sudoers-deploy ../deploy/Caddyfile.shopfront opc@144.24.104.65:/tmp/
```

### 1. Users
```bash
sudo useradd --system --shell /sbin/nologin --home-dir /var/lib/shopfront shopfront
sudo useradd --create-home --shell /bin/bash deploy
```

### 2. Directories and env file
```bash
sudo install -d -o deploy -g shopfront -m 0755 /opt/shopfront
sudo install -d -o shopfront -g shopfront -m 0755 /var/lib/shopfront /var/lib/shopfront/media
sudo install -d -o shopfront -g shopfront -m 0750 /var/lib/shopfront/backups
sudo install -d -o root -g shopfront -m 0750 /etc/shopfront
sudo install -o root -g shopfront -m 0640 /tmp/env.example /etc/shopfront/env
sudoedit /etc/shopfront/env     # set ADMIN_EMAIL and GOOGLE_CLIENT_IDS (and RCLONE_REMOTE later)
```

### 3. Binary, then SELinux labels
```bash
sudo install -o deploy -g shopfront -m 0755 /tmp/shopfront /tmp/backup.sh /opt/shopfront/
sudo restorecon -Rv /opt/shopfront /var/lib/shopfront /etc/shopfront
```
A file moved from a home dir keeps the `user_home_t` label and systemd then refuses to execute it, so run `restorecon` after any manual copy.
CI deploys `scp` straight into `/opt/shopfront`, so the files inherit that directory's label and need no `restorecon`.

### 4. Units
```bash
sudo install -m 0644 /tmp/shopfront.service /tmp/shopfront-backup.service /tmp/shopfront-backup.timer /etc/systemd/system/
sudo restorecon -Rv /etc/systemd/system/shopfront*
sudo systemctl daemon-reload
sudo systemctl enable --now shopfront.service shopfront-backup.timer
systemctl is-active shopfront; systemctl list-timers shopfront-backup.timer
```

### 5. Caddy (existing `echs-caddy.service`, no ExecReload; never start the stock `caddy.service`)
Caddy only reverse-proxies. Go serves `/media` itself (opened through `os.Root`, so symlinks cannot escape `MEDIA_DIR`): Caddy runs as root, unconfined and follows symlinks, so letting it serve a shopfront-owned directory would expose any file on this shared VM. Caddy has no file access to `/var/lib/shopfront`.
```bash
TS=$(date +%Y%m%d%H%M%S)
sudo cp /etc/caddy/Caddyfile /etc/caddy/Caddyfile.bak.$TS
printf '\n' | sudo tee -a /etc/caddy/Caddyfile >/dev/null
sudo tee -a /etc/caddy/Caddyfile </tmp/Caddyfile.shopfront >/dev/null
if sudo /usr/local/bin/caddy validate --config /etc/caddy/Caddyfile \
   && sudo /usr/local/bin/caddy reload --config /etc/caddy/Caddyfile; then
  echo applied
else
  sudo cp /etc/caddy/Caddyfile.bak.$TS /etc/caddy/Caddyfile; echo "failed, restored"
fi
curl -s -o /dev/null -w '%{http_code}\n' https://api.armymedicinesupplier.in/   # any code below 500 = live app alive
curl -fsS https://poojabookdipo.armymedicinesupplier.in/healthz                  # {"ok":true,"db":true}
```
Rollback: `sudo cp /etc/caddy/Caddyfile.bak.$TS /etc/caddy/Caddyfile && sudo /usr/local/bin/caddy reload --config /etc/caddy/Caddyfile`.
Port 8090 stays closed in firewalld; the server binds 127.0.0.1 only.
After the first photo upload, check media caching: `curl -sI https://poojabookdipo.armymedicinesupplier.in/media/<real sha>.webp` must be 200 with `Cache-Control: public, max-age=31536000, immutable`; a missing sha must be 404 without that header.

Also check the first start: `ps -eZ | grep shopfront` (SELinux domain) and `systemctl list-timers shopfront-backup.timer` (the Asia/Kolkata calendar parsed, next run 02:30 IST).

### 6. CI deploy user
```bash
sudo visudo -cf /tmp/sudoers-deploy && sudo install -m 0440 -o root -g root /tmp/sudoers-deploy /etc/sudoers.d/shopfront-deploy
```
This limits `deploy` to `systemctl restart shopfront`.
Generate a keypair on your own machine and append the public key to `/home/deploy/.ssh/authorized_keys` (dir 0700, file 0600, owned by `deploy`) with a `restrict` prefix: `restrict ssh-ed25519 AAAA... ci`.
Host key: on the VM run `cat /etc/ssh/ssh_host_ed25519_key.pub` and prefix it with the IP to make the `SSH_KNOWN_HOSTS` line (`144.24.104.65 ssh-ed25519 AAAA...`). `DEPLOY_HOST` must be that same IP string.

GitHub repo secrets used by `.github/workflows/deploy-server.yml` (set the values yourself, none are in the repo):
- `DEPLOY_HOST`: the VM address
- `DEPLOY_SSH_KEY`: the private key for user `deploy`
- `SSH_KNOWN_HOSTS`: the pinned host key line(s)

A deploy (push to `main` touching `server/**`): test, build arm64, upload `shopfront.new` and `backup.sh.new`, check them, then in one ssh script keep `.prev`, swap, restart, poll `http://127.0.0.1:8090/healthz` for 30 s and restore `.prev` (binary and backup.sh) on any failure; finally one public `/healthz` check (its failure fails the job without rollback).
A change to `deploy/backup.sh` alone ships with the next `server/**` push or a manual workflow dispatch.
CI never applies unit, Caddy or env changes: those are done by hand as above.

## Publishing an APK (as the shopfront user, reading the env file)
```bash
sudo cp app-release.apk /tmp/app.apk && sudo chmod 644 /tmp/app.apk
sudo -u shopfront bash -c 'set -a; . /etc/shopfront/env; exec /opt/shopfront/shopfront publish-apk \
  --file /tmp/app.apk --version-code 1 --version-name 1.0.0 --min-supported 1 --notes "First release"'
```

## Backups
`shopfront-backup.timer` runs `backup.sh` at 02:30 IST as `shopfront`: a consistent `VACUUM INTO` snapshot in `/var/lib/shopfront/backups` (newest 14 kept). Off-site copy via rclone happens only when `RCLONE_REMOTE` is set and `rclone` is installed; otherwise the script says so and exits 0. Off-site backup is not set up yet.
Run now: `sudo systemctl start shopfront-backup.service; journalctl -u shopfront-backup -n 20`.

## Restore
```bash
sudo systemctl stop shopfront
sudo -u shopfront cp /var/lib/shopfront/backups/shopfront-<STAMP>.db /var/lib/shopfront/shopfront.db
sudo -u shopfront rm -f /var/lib/shopfront/shopfront.db-wal /var/lib/shopfront/shopfront.db-shm
sudo systemctl start shopfront
curl -fsS https://poojabookdipo.armymedicinesupplier.in/healthz
```
Test a backup without touching live data:
```bash
sudo dnf install -y sqlite
sudo -u shopfront cp /var/lib/shopfront/backups/shopfront-<STAMP>.db /tmp/restore-test.db
sudo -u shopfront sqlite3 /tmp/restore-test.db 'PRAGMA integrity_check; SELECT count(*) FROM products;'
sudo rm /tmp/restore-test.db
```
