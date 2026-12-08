---
name: dependency-upgrade-cadence
description: Six-monthly procedure for bumping toolchain and dependencies to current stable, on April 1 and October 1 (CI opens the checkpoint issue). Has side effects (PRs, version bumps); fires only when invoked explicitly.
disable-model-invocation: true
---

# Dependency upgrade cadence

The toolchain and dependencies move to current stable every six months: often enough
that tooling never goes years stale, rarely enough that patch releases are not churn.

## When

April 1 and October 1. `.github/workflows/cadence-reminder.yml` opens the checkpoint
issue (label `dependency-cadence`) on the day; the work hangs on that issue. It is a Fixed
Date card: its due date is two weeks after the checkpoint.

## What to bump

Dependabot opens no version-update PRs for Gradle (`open-pull-requests-limit: 0`,
TES-148): this cadence is the only scheduled version pass. Security alerts are separate,
read at the Kanban meeting (guide section "Vulnerabilities"): an alert in a shipped
dependency becomes a Fixed Date card due 60 days after the alert; an alert in a build-only
or test-only dependency is an Intangible card, or is dismissed with a recorded reason.

Everything with a pinned version in `gradle/libs.versions.toml`,
`gradle/wrapper/gradle-wrapper.properties`, `settings.gradle.kts`, and the
`jvmToolchain(N)` calls: Kotlin and the KMP plugin, Gradle, the JDK toolchain floor,
Spotless and ktlint, runtime and test dependencies, settings plugins.

## How

1. Look up the latest stable of each on the web (knowledge cutoffs drift).
2. Check the Kotlin, Gradle, and KGP compatibility matrix; take the highest supported
   triple.
3. Move the JDK toolchain only when the LTS situation calls for it.
4. Ship two or three focused PRs: toolchain (Kotlin, KMP, Gradle, JDK); dev tooling and
   the wrapper; runtime and test dependencies with docs. Precedent: GitHub #257, shipped
   as #258, #259, and a docs PR.
5. Every PR that changes a dependency (a Dependabot security bump too) runs
   `bash scripts/update-dependency-verification.sh` on its branch (macOS with Xcode and the
   Android SDK, about 10 minutes) and commits `gradle/`. Review the diff: new versions only; a
   changed hash for an existing version, or a new key for a group already trusted, is a red
   flag (TES-402). Without it the build fails verification.
6. After the last of those PRs merges, run `Pull request and main` (check.yml) by hand on main:
   only the weekly and manual runs write the Linux jobs' Gradle cache, so until then they download the new
   versions on every run.

## Also, each time

- **Accepted risks.** Revisit every accepted-risk or deferred-dependency issue (for
  example the build-time Dependabot triage, the wrapper `distributionSha256Sum`, the
  `mrz-camera` ABI tooling): has upstream fixed it, or does the deferral hold?
- **CI Xcode pin.** `XCODE_VERSION` in `.github/workflows/check.yml` and `release.yml`
  here, and in tessera-swift's `.github/workflows/ci.yml`, with the `macos-26` runner
  label: take the Xcode the Kotlin compatibility table lists for the new Kotlin, confirm
  the runner-image list has that `Xcode_X.Y.Z.app` and an iOS simulator runtime with an
  iPhone, bump all three together, and regenerate tessera-swift's
  `api/TesseraUI.baseline.json` from CI (the API guard is Xcode-sensitive).
- **Tech-stack index.** Every key in `libs.versions.toml` has its row in TES-A-23.
- **CLAUDE.md health review (5 minutes).** Well under the 200-line cap; no rule crept
  back that belongs in a path rule, a skill, or a hook; every pointer-table link still
  says what it claims; the invariants name what really checks them. Fix it in the
  cadence's docs PR.

## Crypto shipped in the SDK

Each run, check the cryptography libraries that ship inside the SDK and note the
result on the cadence issue:

- **BouncyCastle** (`org.bouncycastle:bcprov-jdk18on`; version in
  `gradle/libs.versions.toml` key `bouncycastle`; once chip reading ships): run
  `gh api /advisories -f ecosystem=maven -f affects=org.bouncycastle:bcprov-jdk18on`
  and confirm no advisory affects the pinned version. Dependabot also raises
  security alerts for it.
- **OpenSSL for iOS chip reading** (pinned in `scripts/build-openssl-ios.sh`: version, SHA-256 of
  the source tarball, and the end of the long-term-support series, 2030-04-08):
  Dependabot does not see it, so check the pinned version against
  https://openssl-library.org/news/vulnerabilities/ and an NVD search for "openssl". To
  upgrade, change the version and the SHA-256 together in that script (the SHA-256 comes from
  OpenSSL's release page); the CI cache key holds the script, so it rebuilds.
