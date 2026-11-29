#!/usr/bin/env bash
# Tests for scripts/ci/gradle-network-retry.sh with a fake gradlew. Hermetic: throwaway folder, no
# network, no waiting. Run: bash scripts/test/gradle-network-retry.test.sh
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
script="$here/../ci/gradle-network-retry.sh"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
fail=0

# fake <behaviour per run, space-separated>: ok, defect, refused. Counts its runs in $tmp/runs.
fake() {
  cat > "$tmp/gradlew" <<EOF
#!/usr/bin/env bash
n=\$(( \$(cat "$tmp/runs" 2>/dev/null || echo 0) + 1 )); echo "\$n" > "$tmp/runs"
set -- $1
shift \$((n - 1)); case "\$1" in
  ok) echo "BUILD SUCCESSFUL"; exit 0 ;;
  defect) echo "e: Unresolved reference: parse"; echo "BUILD FAILED"; exit 1 ;;
  refused) echo "> Could not GET 'https://repo.maven.apache.org/maven2/x.jar'."
           echo "   > Received status code 429 from server: Too Many Requests"; exit 1 ;;
esac
EOF
  chmod +x "$tmp/gradlew"
  rm -f "$tmp/runs"
}
check() { # check <name> <behaviours> <expected exit> <expected runs> [text the output must contain]
  fake "$2"
  set +e
  out="$(GRADLEW="$tmp/gradlew" GRADLE_NETWORK_RETRY_WAITS="0 0" GITHUB_STEP_SUMMARY= bash "$script" check 2>&1)"
  code=$?
  set -e
  runs="$(cat "$tmp/runs")"
  if [ "$code" != "$3" ] || [ "$runs" != "$4" ]; then
    echo "  FAIL: $1: exit $code runs $runs, expected exit $3 runs $4"; fail=1
  fi
  if [ -n "${5:-}" ]; then case "$out" in *"$5"*) ;; *) echo "  FAIL: $1: output lacks '$5'"; fail=1 ;; esac; fi
}

check "passes once" "ok" 0 1
check "a defect is never retried" "defect defect" 1 1
check "a refused download runs again" "refused ok" 0 2 "Download refused, ran again"
check "refused twice, then passes" "refused refused ok" 0 3
check "refused on every run stops after three" "refused refused refused refused" 1 3 "Download refused::"
check "a defect after a retry is returned" "refused defect" 1 2

# On CI the job summary gets one line per retry, and nothing when there was no retry.
summary() { # summary <name> <behaviours> <expected lines in the summary>
  fake "$2"
  : > "$tmp/summary"
  GRADLEW="$tmp/gradlew" GRADLE_NETWORK_RETRY_WAITS="0 0" GITHUB_STEP_SUMMARY="$tmp/summary" \
    bash "$script" check > /dev/null 2>&1 || true
  lines="$(grep -c 'ran `./gradlew check` again' "$tmp/summary" || true)"
  [ "$lines" = "$3" ] || { echo "  FAIL: $1: $lines summary lines, expected $3"; fail=1; }
}
summary "no retry, no summary line" "ok" 0
summary "a defect adds no summary line" "defect" 0
summary "one retry, one summary line" "refused ok" 1
summary "two retries, two summary lines" "refused refused ok" 2

[ "$fail" -eq 0 ] && echo "gradle-network-retry: all passed." || exit 1
