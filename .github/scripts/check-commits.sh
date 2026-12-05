#!/bin/sh
set -eu

pattern='^(feat|fix|refactor|test|docs|perf|build|chore|adr|revert)(\([a-z0-9-]+\))?!?: .+'

bad=$(git log --no-merges --format='%h %s' "$1..$2" | while IFS= read -r line; do
  printf '%s\n' "${line#* }" | grep -Eq "$pattern" || printf '%s\n' "$line"
done)

if [ -n "$bad" ]; then
  echo "::error::Commits not in Conventional Commits form (CONTRIBUTING.md §6):"
  printf '%s\n' "$bad"
  exit 1
fi
echo "Every commit of the pull request follows Conventional Commits."
