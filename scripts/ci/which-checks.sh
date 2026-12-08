#!/usr/bin/env bash
# Decides which build jobs of check.yml a pull request needs, from the files it changes (TES-397).
# A job that cannot be affected by any changed file is skipped, and `Ready to merge` counts a
# skipped job as passed. Main, the weekly run and manual runs always run every job, so a wrong skip
# would still show on main within minutes (and open the main-red issue).
#
# Each file falls in one kind:
#   docs     Markdown anywhere, llms.txt, .claude/, scripts/hooks/, scripts/test/, and .github/
#            except workflows/check.yml and actions/: no build job runs for these.
#   android  source sets android* (androidMain, androidHostTest, ...) and the src/ and api/ of the
#            Android-only modules (emrtd-nfc, mrz-camera, mrz-camera-ui): the JVM job (it checks the
#            API dumps) and the Android job.
#   ios      source sets ios*, apple*, nativeInterop and chipFixturesIos, the src/ and api/ of the
#            iOS-only modules (emrtd-nfc-ios, mrz-camera-ios), and the iOS build scripts: the iOS job.
#   jvm      source sets jvm* and bouncyCastle*, and emrtd-pcsc's src/ and api/: the JVM job and the
#            Maven artifacts job.
#   all      anything else: shared code (commonMain), build files, the CI and its scripts, a kind of
#            file not listed here. Every job runs. A new kind of file is safe by default.
# A platform source set is compiled only for its own platform (Kotlin source-set rules), so a change
# there cannot break another platform's build. Build files are always `all`, also in a module that
# has one platform only. An empty list (nothing reported) counts as `all`.
#
# Input: the changed file paths on stdin, one per line (a renamed file's old path too).
# Output on stdout, for $GITHUB_OUTPUT: jvm=, android=, ios=, maven= (true or false).
# On stderr: one line per job saying why it runs or is skipped.
#
# Run: printf 'mrz-camera/src/androidMain/kotlin/A.kt\n' | bash scripts/ci/which-checks.sh
set -euo pipefail

kind_of() {
  case "$1" in
    .github/workflows/check.yml | .github/actions/*) echo all ;;
    *.md | llms.txt | .claude/* | scripts/hooks/* | scripts/test/* | .github/*) echo docs ;;
    */build.gradle.kts) echo all ;;
    */src/android*/* | emrtd-nfc/src/* | emrtd-nfc/api/* | mrz-camera/src/* | mrz-camera/api/* \
      | mrz-camera-ui/src/* | mrz-camera-ui/api/*) echo android ;;
    */src/ios*/* | */src/apple*/* | */src/nativeInterop/* | */src/chipFixturesIos/* \
      | emrtd-nfc-ios/src/* | emrtd-nfc-ios/api/* | mrz-camera-ios/src/* | mrz-camera-ios/api/* \
      | scripts/build-openssl-ios.sh | scripts/check-ios-framework-symbols.sh) echo ios ;;
    */src/jvm*/* | */src/bouncyCastle*/* | emrtd-pcsc/src/* | emrtd-pcsc/api/*) echo jvm ;;
    *) echo all ;;
  esac
}

seen=""
count=0
while IFS= read -r path || [ -n "$path" ]; do
  [ -n "$path" ] || continue
  count=$((count + 1))
  kind=$(kind_of "$path")
  case " $seen " in *" $kind "*) ;; *) seen="$seen $kind" ;; esac
  [ "$kind" = all ] && { echo "Every job runs: $path can affect them all." >&2; break; }
done
[ "$count" -gt 0 ] || { seen=" all"; echo "Every job runs: no changed file was reported." >&2; }

has() { case " $seen " in *" $1 "*) return 0 ;; esac; return 1; }
decide() { # decide <job> <label> <kinds that need it...>
  local job="$1" label="$2" k
  shift 2
  for k in all "$@"; do
    if has "$k"; then echo "$job=true"; echo "$label: runs ($k change)." >&2; return; fi
  done
  echo "$job=false"
  echo "$label: skipped, not needed for this change." >&2
}
decide jvm "JVM" android jvm
decide android "Android" android
decide ios "iOS" ios
decide maven "Maven artifacts" jvm
