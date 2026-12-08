#!/bin/sh
set -eu

compose() {
  docker compose --env-file .env -f prod.compose.yml "$@"
}

docker network inspect atelie-shared >/dev/null 2>&1 || docker network create atelie-shared >/dev/null
docker network inspect atelie-observability-net >/dev/null 2>&1 || docker network create atelie-observability-net >/dev/null

set_env_value() {
  key=$1 value=$2
  tmp=$(mktemp .env.XXXXXX)
  awk -v key="$key" -v value="$value" '
    BEGIN { found = 0 }
    index($0, key "=") == 1 { print key "=" value; found = 1; next }
    { print }
    END { if (!found) print key "=" value }
  ' .env > "$tmp"
  chmod 600 "$tmp"
  mv "$tmp" .env
}

previous_core=$(compose ps -q atelie-core | xargs -r docker inspect --format '{{.Config.Image}}' 2>/dev/null || true)
previous_nginx=$(compose ps -q nginx | xargs -r docker inspect --format '{{.Config.Image}}' 2>/dev/null || true)

compose config -q
compose pull atelie-core nginx
compose up -d --no-deps atelie-core nginx

healthy() {
  for service in atelie-core nginx; do
    id=$(compose ps -q "$service")
    [ -n "$id" ] || return 1
    status=$(docker inspect --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' "$id")
    [ "$status" = healthy ] || return 1
  done
}

attempt=0
until healthy; do
  attempt=$((attempt + 1))
  if [ "$attempt" -ge 36 ]; then
    echo 'Healthcheck failed; attempting image rollback.' >&2
    if [ -n "$previous_core" ] && [ -n "$previous_nginx" ]; then
      set_env_value CORE_IMAGE "$previous_core"
      set_env_value NGINX_IMAGE "$previous_nginx"
      compose up -d --no-deps --pull never atelie-core nginx || true
    fi
    exit 1
  fi
  sleep 5
done

compose ps atelie-core nginx
