#!/usr/bin/env bash
# Fetches the official KoSIT XRechnung validator configuration and test suite (pinned, checksum-verified).
# Usage: scripts/fetch-kosit.sh [target-dir]   (default: .cache/kosit)
set -euo pipefail

TAG="v2026-08-31"
CONFIG="xrechnung-3.0.2-validator-configuration-2026-08-31.zip"
CONFIG_SHA="2530cd107c414511c5d0462ec10f886910395abfca820db82e83d70bf01221a8"
SUITE="xrechnung-3.0.2-testsuite-2026-08-31.zip"
SUITE_SHA="1e81ef7563e0fa04c0e0b0631318a7e0843a3c0beb57d83ef95ac0c4a095e3d7"

DIR="${1:-$(dirname "$0")/../.cache/kosit}"
mkdir -p "$DIR"
cd "$DIR"

fetch() { # repo file sha dest
  [ -f "$2" ] || curl -fsSL -o "$2" "https://github.com/itplr-kosit/$1/releases/download/$TAG/$2"
  echo "$3  $2" | sha256sum -c --quiet
  rm -rf "$4" && mkdir -p "$4" && unzip -q "$2" -d "$4"
}

fetch validator-configuration-xrechnung "$CONFIG" "$CONFIG_SHA" config
fetch xrechnung-testsuite "$SUITE" "$SUITE_SHA" suite
echo "KoSIT config and test suite $TAG ready in $DIR"
