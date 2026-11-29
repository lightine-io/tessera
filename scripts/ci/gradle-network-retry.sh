#!/usr/bin/env bash
# Runs ./gradlew with the given arguments. When the run fails because a repository refused or
# dropped a download (HTTP 429 or 5xx, a reset or timed-out connection), it waits and runs the
# same command again, at most twice, and says so in a warning on the run page. Any other failure
# is returned at once, with Gradle's own exit code: a red check must mean a defect, and a defect
# is never retried away.
#
# Why: Maven Central limits busy shared networks such as GitHub's hosted runners and asks clients
# to back off rather than retry harder (https://central.sonatype.org/faq/429-error/). Gradle's own
# retry gives up after about three seconds; a temporary block needs minutes. The Gradle cache
# makes this rare: it matters on a run whose cache missed (TES-395).
#
# Settings, for tests: GRADLEW (default ./gradlew), GRADLE_NETWORK_RETRY_WAITS (seconds to wait
# before each retry, space-separated; default "120 300"). When GITHUB_STEP_SUMMARY is set (on CI),
# each retry also adds one line to the job summary, so the run page says the job ran again.
set -uo pipefail

gradlew="${GRADLEW:-./gradlew}"
read -r -a waits <<< "${GRADLE_NETWORK_RETRY_WAITS:-120 300}"
pattern='Received status code (429|5[0-9][0-9])|Could not (GET|HEAD) .https?://|Connection reset|(Read|Connect) timed out|Remote host terminated the handshake'

log="$(mktemp)"
trap 'rm -f "$log"' EXIT

run=1
while :; do
  "$gradlew" "$@" 2>&1 | tee "$log"
  code=${PIPESTATUS[0]}
  [ "$code" -eq 0 ] && exit 0
  grep -Eq "$pattern" "$log" || exit "$code"
  if [ "$run" -gt "${#waits[@]}" ]; then
    echo "::error title=Download refused::A repository refused or dropped a download on all ${run} runs. This is not a defect in the change: run the job again later."
    exit "$code"
  fi
  wait="${waits[$((run - 1))]}"
  echo "::warning title=Download refused, ran again::A repository refused or dropped a download on run ${run}. Waited ${wait} s and ran the same command again. Not a defect in the change."
  grep -E -m 3 "$pattern" "$log" | sed 's/^/    /'
  if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
    echo "- ⚠️ warning: a repository refused or dropped a download on run ${run}; waited ${wait} s and ran \`./gradlew $*\` again. Not a defect in the change." >> "$GITHUB_STEP_SUMMARY"
  fi
  sleep "$wait"
  run=$((run + 1))
done
