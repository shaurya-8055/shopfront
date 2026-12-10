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
sudoedit /etc/shopfront/env     # set GOOGLE_CLIENT_IDS (and RCLONE_REMOTE later)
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
```bash
TS=$(date +%Y%m%d%H%M%S)
sudo cp /etc/caddy/Caddyfile /etc/caddy/Caddyfile.bak.$TS
cat /tmp/Caddyfile.shopfront | sudo tee -a /etc/caddy/Caddyfile >/dev/null
if sudo caddy validate --config /etc/caddy/Caddyfile; then
  sudo caddy reload --config /etc/caddy/Caddyfile
else
  sudo cp /etc/caddy/Caddyfile.bak.$TS /etc/caddy/Caddyfile; echo "invalid, restored"
fi
curl -fsS https://api.armymedicinesupplier.in/ -o /dev/null -w '%{http_code}\n'   # live app still answers
curl -fsS https://poojabookdipo.armymedicinesupplier.in/healthz                   # {"ok":true,"db":true}
```
Rollback: `sudo cp /etc/caddy/Caddyfile.bak.$TS /etc/caddy/Caddyfile && sudo caddy reload --config /etc/caddy/Caddyfile`.
Port 8090 stays closed in firewalld; the server binds 127.0.0.1 only.

### 6. CI deploy user
```bash
sudo visudo -cf /tmp/sudoers-deploy && sudo install -m 0440 -o root -g root /tmp/sudoers-deploy /etc/sudoers.d/shopfront-deploy
```
This limits `deploy` to `systemctl restart shopfront` and `systemctl is-active shopfront`.
Generate a keypair on your own machine, append the public key to `/home/deploy/.ssh/authorized_keys` (dir 0700, file 0600, owned by `deploy`), and get the host key with `ssh-keyscan -t ed25519 144.24.104.65`.

GitHub repo secrets used by `.github/workflows/deploy-server.yml` (set the values yourself, none are in the repo):
- `DEPLOY_HOST`: the VM address
- `DEPLOY_SSH_KEY`: the private key for user `deploy`
- `SSH_KNOWN_HOSTS`: the pinned host key line(s)

A deploy: test, build arm64, upload to `shopfront.new`, keep `shopfront.prev`, swap, restart, poll `/healthz` for 30 s, restore `.prev` and fail on a bad health check.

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
sudo cp /var/lib/shopfront/backups/shopfront-<STAMP>.db /var/lib/shopfront/shopfront.db
sudo rm -f /var/lib/shopfront/shopfront.db-wal /var/lib/shopfront/shopfront.db-shm
sudo chown shopfront:shopfront /var/lib/shopfront/shopfront.db
sudo restorecon -v /var/lib/shopfront/shopfront.db
sudo systemctl start shopfront
curl -fsS https://poojabookdipo.armymedicinesupplier.in/healthz
```
To test a backup without touching live data, open a copy: `sqlite3 /tmp/copy.db 'PRAGMA integrity_check; SELECT count(*) FROM products;'`.
