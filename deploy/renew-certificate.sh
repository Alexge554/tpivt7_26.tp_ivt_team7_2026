#!/usr/bin/env bash
set -euo pipefail
cd /opt/autoreview
exec 9>.deploy.lock
flock -n 9 || exit 0
[[ -f .https-enabled ]] || exit 0

docker run --rm \
  -v "$PWD/letsencrypt:/etc/letsencrypt" \
  -v "$PWD/acme:/var/www/acme" \
  certbot/certbot:latest renew --quiet --non-interactive "$@"

# Certbot runs without the Docker socket. The host reloads renewed certificates.
docker compose --env-file .env -f compose.yml exec -T frontend nginx -t
docker compose --env-file .env -f compose.yml exec -T frontend nginx -s reload
