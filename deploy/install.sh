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
exec 9>"$target/.deploy.lock"
flock -w 300 9
for file in compose.yml nginx.https.conf web-config.js .env.example; do
  install -m 0644 "$source_dir/$file" "$target/$file"
done
nginx_template=nginx.conf
if [[ -f "$target/.https-enabled" ]]; then nginx_template=nginx.https.conf; fi
cat "$source_dir/$nginx_template" > "$target/nginx.conf"
chmod 0644 "$target/nginx.conf"
install -d -m 0755 "$target/acme"
install -d -m 0700 "$target/letsencrypt"
for script in pull.sh enable-https.sh renew-certificate.sh; do
  install -m 0755 "$source_dir/$script" "$target/$script"
done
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
