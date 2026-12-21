#!/bin/sh
set -eu

if [ "$#" -ne 2 ]; then
  echo "Usage: $0 <base-commit> <target-commit>" >&2
  exit 2
fi

base=$(git rev-parse --verify --end-of-options "$1^{commit}")
target=$(git rev-parse --verify --end-of-options "$2^{commit}")

has_changes() {
  if git diff --quiet --no-renames "$base" "$target" -- "$@"; then
    printf 'false\n'
  else
    status=$?
    if [ "$status" -ne 1 ]; then
      return "$status"
    fi
    printf 'true\n'
  fi
}

build_api=$(has_changes apps/api/)
build_web=$(has_changes apps/web/)
configuration_changed=$(has_changes compose.yaml deploy/)

deploy=false
if [ "$build_api" = true ] || [ "$build_web" = true ] || [ "$configuration_changed" = true ]; then
  deploy=true
fi

printf 'build_api=%s\nbuild_web=%s\ndeploy=%s\n' "$build_api" "$build_web" "$deploy"
