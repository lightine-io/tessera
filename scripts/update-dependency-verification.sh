#!/usr/bin/env bash
# Updates gradle/verification-metadata.xml and gradle/verification-keyring.keys after a dependency
# bump (TES-402). Runs every Gradle task CI runs (check.yml) so each dependency any job resolves is
# recorded. macOS with Xcode and the Android SDK is needed: the iOS and Android tasks resolve their
# own dependencies. Takes about ten minutes. Always use the same flags (Gradle docs: Updating
# Verification Metadata). Review `git diff gradle/` afterwards: new versions only; a changed hash for
# an existing version, or a new key for a group already trusted, is a red flag.
#
# Run from the repo root:  bash scripts/update-dependency-verification.sh
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

# Key servers are switched off in the metadata, but Gradle ignores that while it writes, so new
# keys are fetched and added to the keyring file.
./gradlew --write-verification-metadata pgp,sha256 --export-keys \
  --continue --no-configuration-cache --no-build-cache --rerun-tasks \
  check dokkaGenerate publishToMavenLocal -Ptessera.skipSigning=true \
  compileAndroidMain lintAndroidMain \
  :mrz-camera:testAndroidHostTest :mrz-camera-ui:testAndroidHostTest :types:testAndroidHostTest \
  :mrz-core:testAndroidHostTest :telemetry:testAndroidHostTest :mrz-ocr-core:testAndroidHostTest \
  :emrtd-core:testAndroidHostTest :emrtd-nfc:testAndroidHostTest :mrz-camera:verifyMlKitBundledModel \
  iosSimulatorArm64Test compileKotlinIosArm64 \
  :mrz-camera-ios:assembleTesseraCoreDebugXCFramework :mrz-camera-ios:checkTesseraFrameworkHeader \
  :mrz-camera-ios:checkKotlinAbi :emrtd-nfc-ios:checkKotlinAbi :emrtd-core:checkKotlinAbi \
  :mrz-camera-ios:checkOpenSslSymbolClash :mrz-camera-ios:packTesseraCoreXCFramework

# Gradle also writes a binary keyring when none is configured; the project keeps the armored one.
rm -f gradle/verification-keyring.gpg
