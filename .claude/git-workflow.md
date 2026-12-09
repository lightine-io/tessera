# Git and PR mechanics

GitHub Flow: `main` is always shippable, branches are short, every change goes through a
pull request. Prefer small focused PRs; an approved multi-step issue (a docs sweep, for
example) gets one branch and one PR at the end.

## Branch

- `feature/`, `fix/`, `docs/`, or `chore/` (the kind of change), then the card id in
  capitals, then an optional lower-case slug, off `origin/main`:
  `git fetch origin && git checkout -b fix/TES-198-short-name origin/main`. The board sync
  finds the card by the id in capitals. Outside contributors use the GitHub issue number:
  `fix/123`.
- CI (`Change · repository rules hold`) fails any other name; Dependabot's branches are
  exempt.
- A Claude Code worktree starts on `claude/<random>`: rename it before pushing
  (`git branch -m <new-name>`).

## Before you push

- `./gradlew spotlessApply`, then `bash scripts/ci/local-check.sh`: it runs what the Linux
  CI jobs run (the repository rules and their tests, `./gradlew check`, and the Android
  tasks when an Android SDK is set up), stops at the first failure, and prints the command
  that repeats it. `rules`, `jvm` or `android` as its argument runs one part. It reuses
  earlier build results, so add `--clean` (Gradle `--rerun-tasks`, about 75 s more) before a
  push that changes build files or opt-in marks (the script turns it on by itself then), and run
  `ios` on a Mac before a push that changes iOS code (10 to 20 minutes, not in the default run).
  The Maven artifacts check runs on CI only.
- `CHANGELOG.md` entry under `[Unreleased]` (Keep a Changelog groups), or the
  `no-changelog` label when nothing ships. CI `Change · changelog entry or label` checks
  for one or the other; the label also tells the board the issue is Done at merge.
  A change to main sources (`*/src/*Main/`) cannot use the label alone: the PR description
  must also have a line starting `No changelog because:` with the reason (a KDoc-only
  change, for example). Otherwise the release never marks the card.
  The entry is for people who use the SDK: plain words, no issue ids (`TES-n`), and no links
  to private issues or internal decision records. The issue id stays in the PR title and
  the commit; links to public KB pages and to GitHub issues and PRs are fine.
- AI sessions: the push hook runs `scripts/hooks/private-content-scan.sh` (the MRZ guard, plus
  the terms in your gitignored `.claude/private-content-terms.local`). It is silent on
  pass and loud on block. Manual pushes: run it yourself. A generic word that only
  contains a term goes into `FALSE_POSITIVES` in the script, with its reason.

## Commit

Short imperative subject, blank line, then the why. Branch protection requires signed
commits only on `main`: GitHub signs the squash commit it makes at merge, so a
contributor need not sign branch commits. Release tags must be signed too (a tag
ruleset); the maintainer signs them with SSH. Commits an AI session makes end with a
`Co-Authored-By:` line naming the current model.

## Pull request

`gh pr create --base main --title "type(scope): subject (TES-n or #n)" --body-file <file>`,
with the body filled from `.github/pull_request_template.md`. The PR title, or the commit
title for a one-commit PR, becomes the squash commit. The `TES-n` lets the board follow
the PR; outside contributors use the GitHub issue number `#n`.
CI (`Change · title names the card`) checks the pattern and a length of 100 characters or
fewer; editing the title runs it again. Dependabot's titles are exempt.

## What runs when

On a pull request, CI runs only the build jobs a changed file can affect
(`scripts/ci/which-checks.sh` has the rules). Docs, `.claude/`, hooks and other workflows: the
repository rules only. Android-only code: JVM and Android, no iOS. iOS-only code: iOS only.
JVM-only code: JVM and Maven artifacts. Shared code, build files, the CI and any other file:
everything. A skipped job says why in the run summary and passes `Ready to merge`. On `main`,
weekly and on a manual run everything runs, so a wrong skip still shows on `main` at once.

## Merge

Required checks (branch protection on `main`): `Ready to merge`,
`Change · changelog entry or label` and `Change · title names the card`. `Ready to merge` (in `check.yml`) needs every
pull-request job of that workflow and fails when any of them failed or was cancelled, so a
new job there is required as soon as it is added, with no change to branch protection. The
changelog and title checks live in their own workflow (they re-run on a label or title change
without the build), so each is required on its own. In tessera-swift the "Protect main" rule
set requires `Ready to merge` and `Change · title names the card` (TES-397). `Board · card follows the pull request` is advisory. When a required check is renamed, update the
protection and this list in the same PR, and switch the protection only once that PR's new
checks are green, right before merging it.

Every run ends with a summary on its run page: `Ready to merge` gives the verdict, a table
of the checks and the failing tests by name; each job adds its own steps and the local
command that repeats it.

**Strategy: squash merge.** Rebase merge is allowed for a PR whose commits each stand
alone. Merge commits are off in the repository settings. This is the only place the
strategy is written down.

`gh pr merge <n> --squash --auto`, then confirm with
`gh pr view <n> --json state --jq .state` (expect `MERGED`). GitHub deletes the remote
branch; delete the local one (`git branch -d <branch>`). Remove a finished worktree from
the main checkout: `git worktree remove .claude/worktrees/<name>`.

After the merge, the `Pull request and main` workflow (`check.yml`) runs again on `main`. A red run there opens an issue labelled
`main-red` by itself (`main-red-alert.yml`) and the issue closes when `main` is green again.
While that issue is open, fix `main` or run the failed job again before merging anything else:
every new pull request would start from a broken base.

A run that failed only because GitHub had no runner for a job (the job is cancelled with "not
acquired by Runner") is run again once by itself (`runner-retry.yml`). On main, the alert waits for
that second attempt, so such a shortage opens no issue unless it lasts. tessera-swift has no such alert yet
(TES-399): look at its check on `main` after a merge there.
