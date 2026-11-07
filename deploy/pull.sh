#!/usr/bin/env bash
set -euo pipefail

cd "${AUTOREVIEW_DEPLOY_DIR:-/opt/autoreview}"
exec 9>.deploy.lock
flock -n 9 || exit 0

if [[ ! -f .env ]]; then
  echo 'Create /opt/autoreview/.env before the first deployment.'
  exit 0
fi

compose=(docker compose --env-file .env -f compose.yml)
"${compose[@]}" config --quiet
# Pull everything before changing containers; a download failure preserves the running stack.
"${compose[@]}" pull --quiet
# Publishing two latest tags is not atomic. Wait for a matching pair of revisions.
revision=''
images=$("${compose[@]}" config --format json | python3 -c 'import json,sys; s=json.load(sys.stdin)["services"]; print(s["backend"]["image"]); print(s["frontend"]["image"])')
while IFS= read -r image; do
  current=$(docker image inspect --format '{{index .Config.Labels "org.opencontainers.image.revision"}}' "$image")
  if [[ -z "$current" || "$current" == '<no value>' ]]; then
    echo "Missing commit label on $image" >&2
    exit 1
  fi
  if [[ -n "$revision" && "$revision" != "$current" ]]; then
    echo 'Image revisions differ; the next poll will retry after publication finishes.' >&2
    exit 1
  fi
  revision=$current
done <<< "$images"
"${compose[@]}" up -d --no-build --wait --wait-timeout 240
"${compose[@]}" exec -T frontend nginx -t
"${compose[@]}" exec -T frontend nginx -s reload
curl --noproxy '*' --fail --silent --show-error --max-time 15 http://127.0.0.1/healthz > /dev/null
# Keep tagged versions available for rollback; remove only dangling build layers.
docker image prune -f
