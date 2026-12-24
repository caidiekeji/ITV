#!/usr/bin/env bash
# Decode the test-only private keys (committed as *.pem.b64) into keys/*.pem.
# The keys are for signing ITV artifacts in CI and local builds only; they are NOT production keys.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
for name in itv_ota_private itv_store_private; do
  if [ ! -s "$ROOT/keys/$name.pem" ]; then
    base64 -d "$ROOT/keys/$name.pem.b64" > "$ROOT/keys/$name.pem"
    echo "decoded keys/$name.pem"
  fi
done
