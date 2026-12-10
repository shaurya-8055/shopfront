#!/usr/bin/env bash
# Nightly backup, run by shopfront-backup.timer as the shopfront user with /etc/shopfront/env loaded.
set -euo pipefail

/opt/shopfront/shopfront backup --out /var/lib/shopfront/backups

if [ -z "${RCLONE_REMOTE:-}" ]; then
  echo "off-site backup skipped: RCLONE_REMOTE is not set in /etc/shopfront/env"
  exit 0
fi
if ! command -v rclone >/dev/null 2>&1; then
  echo "off-site backup skipped: rclone is not installed"
  exit 0
fi

rclone sync /var/lib/shopfront/backups "$RCLONE_REMOTE:shopfront-db"
rclone copy /var/lib/shopfront/media "$RCLONE_REMOTE:shopfront-media"
echo "off-site backup done"
