#!/bin/sh
set -eu
umask 077

KORA_HOME=${KORA_HOME:-/opt/kora}
BACKUP_ENV=${KORA_BACKUP_ENV:-$KORA_HOME/backup.env}
RESTIC_IMAGE=restic/restic:0.20.0@sha256:93999df80d4ac6cb148e82d2ef1fe6a81996f17ff535e772723538211b31555a
DUMP_NAME=kora.dump
RESTIC_HOST=kora
RESTIC_TAG=postgres

cd "$KORA_HOME"

compose() {
  docker compose --env-file .env --env-file release.env \
    -f docker-compose.yml -f docker-compose.prod.yml "$@"
}

restic() {
  docker run --rm -i --env-file "$BACKUP_ENV" \
    -v kora-restic-cache:/root/.cache/restic "$RESTIC_IMAGE" "$@"
}

notify() {
  webhook=$(sed -n 's/^DISCORD_WEBHOOK_URL=//p' "$BACKUP_ENV" | tail -n 1)
  [ -n "$webhook" ] || return 0
  curl --fail --silent --show-error --max-time 10 -H 'Content-Type: application/json' \
    -d "{\"username\":\"Kora backup\",\"allowed_mentions\":{\"parse\":[]},\"content\":\"$1\"}" \
    "$webhook" > /dev/null || echo "Discord did not accept the notification" >&2
}

fail() {
  echo "$1" >&2
  notify "❌ $1"
  exit 1
}

postgres_container() {
  container=$(compose ps --quiet postgres)
  [ -n "$container" ] || fail "kora-backup: PostgreSQL is not running"
  printf '%s\n' "$container"
}

backup() {
  postgres_container > /dev/null
  dump=$(mktemp)
  trap 'rm -f "$dump"' EXIT
  # shellcheck disable=SC2016
  compose exec -T postgres sh -c \
    'exec pg_dump --username="$POSTGRES_USER" --dbname="$POSTGRES_DB" --format=custom --compress=0' \
    > "$dump" || fail "kora-backup: pg_dump failed, nothing was sent"
  [ -s "$dump" ] || fail "kora-backup: pg_dump produced an empty dump, nothing was sent"
  restic backup --stdin --stdin-filename "$DUMP_NAME" --host "$RESTIC_HOST" --tag "$RESTIC_TAG" \
    --quiet < "$dump" || fail "kora-backup: restic could not store the dump"
  restic forget --host "$RESTIC_HOST" --tag "$RESTIC_TAG" \
    --keep-daily 7 --keep-weekly 4 --keep-monthly 12 --prune --quiet \
    || fail "kora-backup: the dump is stored, but the retention policy failed"
  echo "kora-backup: dump of $(wc -c < "$dump") bytes stored"
}

query() {
  docker exec "$restore" psql --username=postgres --dbname=kora --no-align --tuples-only \
    --set=ON_ERROR_STOP=1 --command="$1"
}

verify() {
  restic check --read-data-subset=5% --quiet || fail "kora-backup: the repository failed its integrity check"

  image=$(docker inspect --format '{{.Config.Image}}' "$(postgres_container)")
  restore=kora-restore-check-$$
  dump=$(mktemp)
  trap 'docker rm --force "$restore" > /dev/null 2>&1; rm -f "$dump"' EXIT

  restic dump --host "$RESTIC_HOST" --tag "$RESTIC_TAG" latest "$DUMP_NAME" > "$dump" \
    || fail "kora-backup: the latest backup could not be read"
  docker run --detach --name "$restore" --env POSTGRES_PASSWORD="$(od -An -N16 -tx1 /dev/urandom | tr -d ' \n')" \
    --tmpfs /var/lib/postgresql/data "$image" > /dev/null

  waited=0
  until docker logs "$restore" 2>&1 | grep -q 'PostgreSQL init process complete' \
      && docker exec "$restore" pg_isready --username=postgres --quiet; do
    waited=$((waited + 1))
    [ "$waited" -le 90 ] || fail "kora-backup: the restore database did not start"
    sleep 1
  done

  docker exec "$restore" createdb --username=postgres kora
  docker exec -i "$restore" pg_restore --username=postgres --dbname=kora \
    --no-owner --no-acl --exit-on-error < "$dump" || fail "kora-backup: the latest backup does not restore"

  migrations=$(query "SELECT count(*) FROM flyway_schema_history WHERE success")
  entries=$(query "SELECT count(*) FROM ledger_entries")
  unbalanced=$(query "SELECT count(*) FROM (SELECT transaction_id, currency FROM ledger_entries
    GROUP BY transaction_id, currency
    HAVING sum(CASE WHEN type = 'DEBIT' THEN amount ELSE 0 END)
        <> sum(CASE WHEN type = 'CREDIT' THEN amount ELSE 0 END)) AS unbalanced")

  [ "$migrations" -gt 0 ] || fail "kora-backup: the restored database has no applied migration"
  [ "$unbalanced" -eq 0 ] || fail "kora-backup: the restored ledger has $unbalanced unbalanced transaction(s)"

  result="restore verified: $migrations migrations, $entries ledger entries, every transaction balanced"
  echo "kora-backup: $result"
  notify "✅ $result"
}

case "${1:-}" in
  init)   restic init ;;
  backup) backup ;;
  verify) verify ;;
  *)      echo "usage: kora-backup init|backup|verify" >&2; exit 2 ;;
esac
