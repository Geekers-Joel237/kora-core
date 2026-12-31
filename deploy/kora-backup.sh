#!/bin/sh
set -eu
umask 077

KORA_HOME=${KORA_HOME:-/opt/kora}
BACKUP_ENV=${KORA_BACKUP_ENV:-$KORA_HOME/backup.env}
WALG_ENV=${KORA_WALG_ENV:-$KORA_HOME/walg.env}
METRICS_DIR=${KORA_METRICS_DIR:-/var/lib/kora-metrics}
WALG=/usr/local/bin/wal-g
CA_BUNDLE=/etc/ssl/certs/ca-certificates.crt
WALG_RETAIN_FULL=7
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

record_success() {
  [ -d "$METRICS_DIR" ] || return 0
  file="$METRICS_DIR/kora-backup-$1.prom"
  {
    echo '# HELP kora_backup_last_success_timestamp_seconds When a backup step last succeeded.'
    echo '# TYPE kora_backup_last_success_timestamp_seconds gauge'
    echo "kora_backup_last_success_timestamp_seconds{kind=\"$1\"} $(date +%s)"
  } > "$file.tmp"
  chmod 644 "$file.tmp"
  mv "$file.tmp" "$file"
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
  record_success dump
}

base() {
  postgres_container > /dev/null
  # shellcheck disable=SC2016
  compose exec -T postgres sh -c \
    'PGUSER="$POSTGRES_USER" PGDATABASE="$POSTGRES_DB" exec wal-g backup-push "$PGDATA"' \
    || fail "kora-backup: the base backup failed"
  compose exec -T postgres wal-g delete retain FULL "$WALG_RETAIN_FULL" --confirm \
    || fail "kora-backup: the base backup is stored, but the retention policy failed"
  echo "kora-backup: base backup stored, the last $WALG_RETAIN_FULL kept"
  record_success base
}

query() {
  docker exec "$1" psql --username="$2" --dbname="$3" --no-align --tuples-only \
    --set=ON_ERROR_STOP=1 --command="$4"
}

check_ledger() {
  migrations=$(query "$1" "$2" "$3" "SELECT count(*) FROM flyway_schema_history WHERE success")
  entries=$(query "$1" "$2" "$3" "SELECT count(*) FROM ledger_entries")
  unbalanced=$(query "$1" "$2" "$3" "SELECT count(*) FROM (SELECT transaction_id, currency FROM ledger_entries
    GROUP BY transaction_id, currency
    HAVING sum(CASE WHEN type = 'DEBIT' THEN amount ELSE 0 END)
        <> sum(CASE WHEN type = 'CREDIT' THEN amount ELSE 0 END)) AS unbalanced")

  [ "$migrations" -gt 0 ] || fail "kora-backup: the $4 restore has no applied migration"
  [ "$unbalanced" -eq 0 ] || fail "kora-backup: the $4 restore has $unbalanced unbalanced transaction(s)"
}

verify() {
  restic check --read-data-subset=5% --quiet || fail "kora-backup: the repository failed its integrity check"

  production=$(postgres_container)
  image=$(docker inspect --format '{{.Config.Image}}' "$production")
  user=$(docker exec "$production" printenv POSTGRES_USER)
  db=$(docker exec "$production" printenv POSTGRES_DB)
  restore=kora-restore-check-$$
  pitr=kora-pitr-check-$$
  dump=$(mktemp)
  trap 'docker rm --force "$restore" "$pitr" > /dev/null 2>&1; rm -f "$dump"' EXIT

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
  check_ledger "$restore" postgres kora dump
  dump_result="dump: $migrations migrations, $entries ledger entries"

  # shellcheck disable=SC2016
  docker run --detach --name "$pitr" --env-file "$WALG_ENV" \
    -v "$WALG:$WALG:ro" -v "$CA_BUNDLE:$CA_BUNDLE:ro" --tmpfs /var/lib/postgresql/data --entrypoint sh "$image" -c '
      wal-g backup-fetch "$PGDATA" LATEST &&
      touch "$PGDATA/recovery.signal" &&
      chown -R postgres:postgres "$PGDATA" && chmod 700 "$PGDATA" &&
      exec docker-entrypoint.sh postgres -c archive_mode=off \
        -c "restore_command=wal-g wal-fetch %f %p" -c recovery_target_action=promote' > /dev/null

  waited=0
  until [ "$(query "$pitr" "$user" "$db" "SELECT NOT pg_is_in_recovery()" 2>/dev/null)" = "t" ]; do
    if [ "$(docker inspect --format '{{.State.Running}}' "$pitr")" != "true" ]; then
      docker logs --tail 20 "$pitr" >&2
      fail "kora-backup: the latest base backup and its WAL do not restore"
    fi
    waited=$((waited + 1))
    [ "$waited" -le 900 ] || fail "kora-backup: the point-in-time restore did not finish replaying the WAL"
    sleep 1
  done
  check_ledger "$pitr" "$user" "$db" point-in-time
  latest=$(query "$pitr" "$user" "$db" "SELECT coalesce(to_char(max(created_at) AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI UTC'), 'none') FROM ledger_entries")
  pitr_result="point in time: $migrations migrations, $entries ledger entries, latest entry $latest"

  result="restores verified, every transaction balanced — $dump_result; $pitr_result"
  echo "kora-backup: $result"
  notify "✅ $result"
  record_success verify
}

case "${1:-}" in
  init)   restic init ;;
  backup) backup ;;
  base)   base ;;
  verify) verify ;;
  *)      echo "usage: kora-backup init|backup|base|verify" >&2; exit 2 ;;
esac
