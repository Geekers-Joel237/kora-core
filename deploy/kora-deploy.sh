#!/bin/sh
set -eu
umask 077

KORA_HOME=${KORA_HOME:-/opt/kora}
IMAGE=ghcr.io/geekers-joel237/kora-core
WAIT_SECONDS=180

request=${SSH_ORIGINAL_COMMAND:-$*}
if ! printf '%s\n' "$request" | grep -Eqx 'deploy api/v[0-9]+\.[0-9]+\.[0-9]+ sha256:[0-9a-f]{64}'; then
  echo "refused: expected 'deploy api/vMAJOR.MINOR.PATCH sha256:<64 hex digits>'" >&2
  exit 2
fi
tag=$(printf '%s' "$request" | cut -d ' ' -f 2)
digest=$(printf '%s' "$request" | cut -d ' ' -f 3)

cd "$KORA_HOME"

compose() {
  docker compose --env-file .env --env-file release.env \
    -f docker-compose.yml -f docker-compose.prod.yml "$@"
}

git fetch --quiet --tags origin
if ! git rev-parse --quiet --verify "refs/tags/$tag^{commit}" > /dev/null; then
  echo "refused: no tag $tag in the repository" >&2
  exit 3
fi

previous_commit=$(git rev-parse HEAD)
if [ -f release.env ]; then
  cp release.env release.env.previous
else
  rm -f release.env.previous
fi

git checkout --quiet --detach "$tag"
printf '# %s\nKORA_IMAGE=%s@%s\n' "$tag" "$IMAGE" "$digest" > release.env

echo "deploying $tag as $IMAGE@$digest"
if compose pull --quiet app && compose up --detach --wait --wait-timeout "$WAIT_SECONDS"; then
  rm -f release.env.previous
  echo "deployed $tag"
  exit 0
fi

echo "$tag did not start, or did not become healthy within ${WAIT_SECONDS}s: rolling back" >&2
compose logs --tail 50 app >&2 || true
git checkout --quiet --detach "$previous_commit"
if [ -f release.env.previous ]; then
  mv release.env.previous release.env
  if compose up --detach --wait --wait-timeout "$WAIT_SECONDS"; then
    echo "rolled back to $(head -n 1 release.env | cut -c 3-)" >&2
  else
    echo "the rollback did not become healthy either: intervene by hand" >&2
  fi
else
  echo "first deployment: nothing to roll back to" >&2
fi
exit 1
