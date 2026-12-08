#!/usr/bin/env bash
# Tests for scripts/ci/local-check.sh: its checks are the ones check.yml runs, both ways, so the
# local command cannot drift from CI. Reads the files only; runs no check and no Gradle.
# Run: bash scripts/test/local-check.test.sh
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
root="$here/../.."
workflow="$root/.github/workflows/check.yml"
list="$(bash "$root/scripts/ci/local-check.sh" --list)"
fail=0

# The commands of one job in check.yml: every `run:` line and every line of a `run: |` block.
job_commands() { # job_commands <job id>
  awk -v job="  $1:" '
    $0 == job { on = 1; next }
    on && /^  [a-z][a-z-]*:$/ { exit }
    on && /^ *run: \|/ { block = 1; next }
    on && block && /^          [^ ]/ { sub(/^ +/, ""); print; next }
    on && block { block = 0 }
    on && /^ *run: / { sub(/^ *run: /, ""); print }
  ' "$workflow"
}

ci_rules="$(job_commands repo-rules)"
ci_ios="$(job_commands ios-compile)"
local_cmds="$(printf '%s\n' "$list" | cut -f2)"

# Every script the repo-rules job runs is run locally (the branch check differs in form: locally it
# names the current branch; the summary writer is CI-only).
while IFS= read -r cmd; do
  case "$cmd" in
    "bash scripts/ci/check-branch-name.sh" | "python3 -I scripts/ci/job-summary.py") ;;
    *scripts/*)
      grep -qxF -- "$cmd" <<< "$local_cmds" || { echo "  FAIL: check.yml runs '$cmd'; local-check.sh does not"; fail=1; } ;;
  esac
done <<< "$ci_rules"

# Every local rule is run by the repo-rules job (the branch name and the size cap differ in form).
while IFS=$'\t' read -r name cmd; do
  case "$name" in
    "branch name") grep -qF "bash scripts/ci/check-branch-name.sh" <<< "$ci_rules" || { echo "  FAIL: no branch check in CI"; fail=1; } ;;
    *"size cap"*) grep -qF -- '-le 200 ]' <<< "$ci_rules" || { echo "  FAIL: no size cap in CI"; fail=1; } ;;
    JVM:*) grep -qxF "bash scripts/ci/gradle-network-retry.sh ${cmd#./gradlew }" <<< "$(job_commands check)" || { echo "  FAIL: JVM command differs from check.yml"; fail=1; } ;;
    Android:*) grep -qxF "bash scripts/ci/gradle-network-retry.sh ${cmd#./gradlew }" <<< "$(job_commands android-compile)" || { echo "  FAIL: Android tasks differ from check.yml"; fail=1; } ;;
    "iOS: gradle tasks") grep -qxF "bash scripts/ci/gradle-network-retry.sh ${cmd#./gradlew }" <<< "$ci_ios" || { echo "  FAIL: iOS Gradle tasks differ from check.yml"; fail=1; } ;;
    "iOS: framework symbols") grep -qxF -- "$cmd" <<< "$ci_ios" || { echo "  FAIL: iOS symbols command differs from check.yml"; fail=1; } ;;
    *) grep -qxF -- "$cmd" <<< "$ci_rules" || { echo "  FAIL: local-check.sh runs '$cmd'; check.yml does not"; fail=1; } ;;
  esac
done <<< "$list"

# Both iOS steps of the job are run locally, in order, and the job's REPEAT line points at the group.
grep -qxF -- "$(printf '%s\n' "$list" | awk -F'\t' '$1 == "iOS: framework symbols" { print $2 }')" <<< "$ci_ios" || { echo "  FAIL: ios-compile has no symbols step like local-check.sh"; fail=1; }
ci_steps="$(grep -c '^bash scripts/ci/gradle-network-retry.sh\|^scripts/check-ios-framework-symbols.sh' <<< "$ci_ios" || true)"
[ "$ci_steps" -eq 2 ] || { echo "  FAIL: ios-compile runs $ci_steps checks (Gradle, symbols); local-check.sh ios runs 2: update both"; fail=1; }
grep -qF 'REPEAT: bash scripts/ci/local-check.sh ios' "$workflow" || { echo "  FAIL: ios-compile REPEAT does not point at local-check.sh ios"; fail=1; }

[ -n "$ci_rules" ] || { echo "  FAIL: found no commands in the repo-rules job"; fail=1; }

[ "$fail" -eq 0 ] && echo "local-check: all passed." || exit 1
