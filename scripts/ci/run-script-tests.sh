#!/usr/bin/env bash
# Runs every hook and script test under scripts/test/ and stops at the first failure. Hermetic:
# each test uses throwaway temp folders and never touches the checkout.
# Run from the repo root: bash scripts/ci/run-script-tests.sh
set -euo pipefail
python3 -I scripts/test/test_check_docs.py
python3 -I scripts/test/test_check_no_network_or_logging.py
python3 -I scripts/test/test_ci_summary.py
bash scripts/test/session-banner.test.sh
bash scripts/test/gradle-network-retry.test.sh
bash scripts/test/main-red-alert.test.sh
bash scripts/test/board-check-filters.test.sh
bash scripts/test/stop-handoff-check.test.sh
bash scripts/test/private-content-scan.test.sh
bash scripts/test/outward-content-scan.test.sh
bash scripts/test/block-screenshot.test.sh
bash scripts/test/prefer-dev-wrappers.test.sh
bash scripts/test/block-secret-reads.test.sh
bash scripts/test/check-readme-version.test.sh
bash scripts/test/check-no-chip-binaries.test.sh
bash scripts/test/local-check.test.sh
bash scripts/test/branch-and-title.test.sh
bash scripts/test/check-changelog-or-label.test.sh
bash scripts/test/ci-gates.test.sh
