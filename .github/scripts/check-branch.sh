#!/bin/sh
set -eu

head_ref=$1
base_ref=$2
slug='[a-z0-9]+(-[a-z0-9]+)*'
release='release/(api|mobile)-v[0-9]+\.[0-9]+'

case "$base_ref" in
  develop) allowed="^((feature|fix|hotfix)/${slug}|${release})$" ;;
  main)    allowed="^(hotfix/${slug}|${release})$" ;;
  *)       allowed='^$' ;;
esac

if printf '%s\n' "$head_ref" | grep -Eq "$allowed"; then
  echo "'$head_ref' may be merged into '$base_ref'."
else
  echo "::error::'$head_ref' may not be merged into '$base_ref'."
  echo "Into develop: feature/<slug>, fix/<slug>, hotfix/<slug>, release/(api|mobile)-v<major>.<minor>."
  echo "Into main:    hotfix/<slug>, release/(api|mobile)-v<major>.<minor>."
  echo "A slug is lower-case kebab-case: feature/payment-method-providers."
  exit 1
fi
