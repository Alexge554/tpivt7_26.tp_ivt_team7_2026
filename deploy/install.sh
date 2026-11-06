#!/usr/bin/env bash
set -euo pipefail

if [[ $EUID -ne 0 ]]; then
  echo 'Run this script with sudo.' >&2
  exit 1
fi

source_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
target=/opt/autoreview
docker info > /dev/null
docker compose version
install -d -m 0700 "$target"
for file in compose.yml nginx.conf web-config.js .env.example; do
  install -m 0644 "$source_dir/$file" "$target/$file"
done
install -m 0755 "$source_dir/pull.sh" "$target/pull.sh"
if [[ ! -f "$target/.env" ]]; then
  install -m 0600 "$source_dir/.env.example" "$target/.env"
fi

# Enable polling only after the operator has configured .env and tested a deployment.
cat > "$target/autoreview.cron" <<'CRON'
SHELL=/bin/bash
PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
*/2 * * * * root /bin/bash /opt/autoreview/pull.sh >> /var/log/autoreview-deploy.log 2>&1
CRON
chmod 0644 "$target/autoreview.cron"
cat > /etc/logrotate.d/autoreview <<'LOGROTATE'
/var/log/autoreview-deploy.log {
    weekly
    rotate 4
    compress
    missingok
    notifempty
    copytruncate
}
LOGROTATE
chmod 0644 /etc/logrotate.d/autoreview
echo 'Deployment files installed in /opt/autoreview; existing .env preserved.'
echo 'Configure .env, run pull.sh, then install autoreview.cron into /etc/cron.d/autoreview.'
