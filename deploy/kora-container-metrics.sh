#!/bin/sh
set -eu

METRICS_DIR=${KORA_METRICS_DIR:-/var/lib/kora-metrics}
CGROUP_ROOT=${KORA_CGROUP_ROOT:-/sys/fs/cgroup/system.slice}
CONTAINERS=${KORA_CONTAINERS:-kora-postgres kora-app kora-caddy kora-alloy}

out="$METRICS_DIR/kora-containers.prom"
tmp="$out.tmp"

metric() {
  printf '%s{name="%s"} %s\n' "$1" "$2" "$3"
}

cgroup_value() {
  [ -r "$1" ] || return 1
  value=$(cat "$1")
  [ "$value" != "max" ] || return 1
  printf '%s' "$value"
}

{
  echo '# HELP kora_container_up 1 when the container exists and runs.'
  echo '# TYPE kora_container_up gauge'
  echo '# HELP kora_container_healthy 1 when Docker reports the container healthy; absent without a health check.'
  echo '# TYPE kora_container_healthy gauge'
  echo '# HELP kora_container_restarts Restarts by Docker since the container was created.'
  echo '# TYPE kora_container_restarts gauge'
  echo '# HELP kora_container_oom_killed 1 when the last stop was an OOM kill.'
  echo '# TYPE kora_container_oom_killed gauge'
  echo '# HELP kora_container_started_time_seconds When the container last started.'
  echo '# TYPE kora_container_started_time_seconds gauge'
  echo '# HELP kora_container_memory_bytes Memory used, from the cgroup.'
  echo '# TYPE kora_container_memory_bytes gauge'
  echo '# HELP kora_container_memory_limit_bytes Memory limit, from the cgroup.'
  echo '# TYPE kora_container_memory_limit_bytes gauge'
  echo '# HELP kora_container_cpu_seconds_total CPU time used, from the cgroup.'
  echo '# TYPE kora_container_cpu_seconds_total counter'
  echo '# HELP kora_container_oom_kills_total OOM kills inside the container, from the cgroup.'
  echo '# TYPE kora_container_oom_kills_total counter'

  for name in $CONTAINERS; do
    if ! info=$(docker inspect --format \
        '{{.Id}} {{.State.Running}} {{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}} {{.RestartCount}} {{.State.OOMKilled}} {{.State.StartedAt}}' \
        "$name" 2> /dev/null); then
      metric kora_container_up "$name" 0
      continue
    fi
    set -- $info
    id=$1 running=$2 health=$3 restarts=$4 oom=$5 started=$6

    [ "$running" = true ] && metric kora_container_up "$name" 1 || metric kora_container_up "$name" 0
    case "$health" in
      healthy) metric kora_container_healthy "$name" 1 ;;
      none) ;;
      *) metric kora_container_healthy "$name" 0 ;;
    esac
    metric kora_container_restarts "$name" "$restarts"
    [ "$oom" = true ] && metric kora_container_oom_killed "$name" 1 || metric kora_container_oom_killed "$name" 0
    metric kora_container_started_time_seconds "$name" "$(date -d "$started" +%s)"

    cgroup="$CGROUP_ROOT/docker-$id.scope"
    [ "$running" = true ] && [ -d "$cgroup" ] || continue
    if memory=$(cgroup_value "$cgroup/memory.current"); then
      metric kora_container_memory_bytes "$name" "$memory"
    fi
    if limit=$(cgroup_value "$cgroup/memory.max"); then
      metric kora_container_memory_limit_bytes "$name" "$limit"
    fi
    if [ -r "$cgroup/cpu.stat" ]; then
      metric kora_container_cpu_seconds_total "$name" \
        "$(awk '$1 == "usage_usec" { printf "%.6f", $2 / 1000000 }' "$cgroup/cpu.stat")"
    fi
    if [ -r "$cgroup/memory.events" ]; then
      metric kora_container_oom_kills_total "$name" \
        "$(awk '$1 == "oom_kill" { print $2 }' "$cgroup/memory.events")"
    fi
  done
} > "$tmp"

chmod 644 "$tmp"
mv "$tmp" "$out"
