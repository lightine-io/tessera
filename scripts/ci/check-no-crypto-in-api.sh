#!/usr/bin/env bash
# The chip cryptography's library is an `implementation` dependency (ADR-031 point 2): no
# BouncyCastle type may reach the public API, or apps would be tied to its version. The ABI
# dumps list every public signature, so a name in them is a leak.
# Run from the repo root: bash scripts/ci/check-no-crypto-in-api.sh
set -e
if git grep -nE 'org[./]bouncycastle' -- '*/api/*'; then
  echo "::error::A BouncyCastle type is in a public API dump (listed above). Keep it internal (ADR-031 point 2)."
  exit 1
fi
