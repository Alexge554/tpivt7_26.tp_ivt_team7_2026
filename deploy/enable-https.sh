#!/usr/bin/env bash
set -euo pipefail
if [[ $EUID -ne 0 || $# -ne 1 ]]; then
  echo 'Usage: sudo bash /opt/autoreview/enable-https.sh PUBLIC_IPV4' >&2
  exit 1
fi
public_ip=$1
python3 -c 'import ipaddress,sys; ip=ipaddress.IPv4Address(sys.argv[1]); assert ip.is_global, "A public IPv4 address is required"' "$public_ip"
cd /opt/autoreview
exec 9>.deploy.lock
flock -w 300 9
compose=(docker compose --env-file .env -f compose.yml)
"${compose[@]}" config --quiet
# Install the new mounts and port before requesting a certificate.
"${compose[@]}" up -d --no-build --wait --wait-timeout 240
"${compose[@]}" exec -T frontend nginx -t
"${compose[@]}" exec -T frontend nginx -s reload
docker pull certbot/certbot:latest
certbot=(docker run --rm -v "$PWD/letsencrypt:/etc/letsencrypt" -v "$PWD/acme:/var/www/acme" certbot/certbot:latest)
options=(certonly --non-interactive --webroot --webroot-path /var/www/acme
  --ip-address "$public_ip" --preferred-profile shortlived --cert-name autoreview
  --agree-tos --register-unsafely-without-email)
# Validate the public HTTP challenge against staging before obtaining a trusted cert.
"${certbot[@]}" "${options[@]}" --dry-run
"${certbot[@]}" "${options[@]}" --keep-until-expiring

install -m 0600 .env .env.before-https
install -m 0644 nginx.conf nginx.conf.before-https
rollback() {
  status=$?
  if [[ $status -ne 0 ]]; then
    echo 'HTTPS activation failed; restoring the previous application configuration.' >&2
    cat .env.before-https > .env
    cat nginx.conf.before-https > nginx.conf
    "${compose[@]}" up -d --no-build --force-recreate --wait --wait-timeout 240 backend frontend || true
  fi
  exit "$status"
}
trap rollback EXIT
python3 - "$public_ip" <<'PY'
from pathlib import Path
import sys
path = Path('.env')
updates = {'PUBLIC_URL': 'https://' + sys.argv[1], 'SESSION_COOKIE_SECURE': 'true'}
lines = path.read_text().splitlines()
result = []
seen = set()
for line in lines:
    key = line.split('=', 1)[0].strip()
    if key in updates:
        result.append(key + '=' + updates[key])
        seen.add(key)
    else:
        result.append(line)
result.extend(key + '=' + value for key, value in updates.items() if key not in seen)
path.write_text('\n'.join(result) + '\n')
PY
# Preserve the inode of the bind-mounted configuration file.
cat nginx.https.conf > nginx.conf
"${compose[@]}" up -d --no-build --force-recreate --wait --wait-timeout 240 backend frontend
curl --noproxy '*' --fail --silent --show-error --max-time 20 \
  --resolve "$public_ip:443:127.0.0.1" "https://$public_ip/api/v1/config" > /dev/null
cat > /etc/cron.d/autoreview-certificate <<'CRON'
SHELL=/bin/bash
PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
17 */6 * * * root /bin/bash /opt/autoreview/renew-certificate.sh >> /var/log/autoreview-deploy.log 2>&1
CRON
chmod 0644 /etc/cron.d/autoreview-certificate
systemctl enable --now cron
touch .https-enabled
trap - EXIT
echo "HTTPS enabled: https://$public_ip"
echo "Update GitHub OAuth Homepage URL and Redirect URI to HTTPS before testing sign-in."
