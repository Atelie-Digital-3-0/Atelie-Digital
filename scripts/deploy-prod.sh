#!/usr/bin/env bash
set -euo pipefail
umask 077
root=${ATELIE_ROOT:-/opt/atelie}
exec 9>"$root/.deploy.lock"
flock -w 600 9
[[ $REVISION == "$(git rev-parse HEAD)" ]] || exit 1
base="$root/core"
services=(atelie-core nginx)

mkdir -p "$base/releases"
release=$(mktemp -d "$base/releases/$REVISION.XXXXXXXX")
previous=$(readlink -e "$base/current" || true)
cp prod.compose.yml "$release/"
printf '%s\n' "${PROD_ENV_FILE:?}" | sed -E '/^(CORE|NGINX)_IMAGE=/d' > "$release/.env"
[[ $CORE_REF =~ @sha256:[0-9a-f]{64}$ ]] || exit 1
printf 'CORE_IMAGE=%s\n' "$CORE_REF" >> "$release/.env"
[[ $NGINX_REF =~ @sha256:[0-9a-f]{64}$ ]] || exit 1
printf 'NGINX_IMAGE=%s\n' "$NGINX_REF" >> "$release/.env"
sh scripts/validate-prod-env.sh "$release/.env"

compose() {
  docker compose --env-file .env -f prod.compose.yml "$@"
}

cd "$release"
compose config -q
for network in atelie-shared atelie-observability-net; do
  docker network inspect "$network" >/dev/null 2>&1 || docker network create "$network" >/dev/null
done
compose pull "${services[@]}"

start() {
  compose up -d --pull never --wait --wait-timeout 300 "${services[@]}"
}

link_release() {
  ln -sfn "$1" "$base/.$2.new"
  mv -Tf "$base/.$2.new" "$base/$2"
}

if start; then
  if [[ -f $previous/prod.compose.yml ]]; then
    link_release "$previous" previous
  fi
  link_release "$release" current
  echo "Deployed $REVISION"
else
  compose ps --all "${services[@]}" || true
  if [[ -f $previous/prod.compose.yml ]]; then
    echo 'Restoring previous configuration and images.' >&2
    cd "$previous"
    start || echo 'Rollback failed. Manual recovery required.' >&2
  else
    echo 'No previous release. Inspect the first deployment.' >&2
  fi
  exit 1
fi
