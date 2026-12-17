#!/usr/bin/env bash
set -euo pipefail

tool=${1:?Usage: install.sh maestro|perfetto destination}
destination=${2:?Provide a writable tool directory}
case "$tool" in
  maestro)
    url=https://github.com/mobile-dev-inc/Maestro/releases/download/cli-2.14.0/maestro.zip
    sha256=8ec4d45b57d8fe1cabac5063fba93fe8badd1b0768a01918be2c192b28b96500
    executable=maestro/bin/maestro
    ;;
  perfetto)
    [[ $(uname -s)-$(uname -m) == Linux-x86_64 ]]
    url=https://github.com/google/perfetto/releases/download/v59.1/linux-amd64.zip
    sha256=7deb8c2572c6ae7ec80cd719d388041079827b0c44a1659694d5d88faa4f501e
    executable=linux-amd64/trace_processor_shell
    ;;
  *) printf 'Unknown toolkit component: %s\n' "$tool" >&2; exit 2 ;;
esac

mkdir -p "$destination"
destination=$(cd "$destination" && pwd)
archive=$(mktemp)
trap 'rm -f "$archive"' EXIT
curl --fail --silent --show-error --location --retry 3 --output "$archive" "$url"
printf '%s  %s\n' "$sha256" "$archive" | sha256sum --check --status
unzip -qo "$archive" -d "$destination"
chmod +x "$destination/$executable"
printf '%s\n' "$destination/$executable"
