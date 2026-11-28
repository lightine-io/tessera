# Issue style

How every issue on the `TES` board is written. Decided in TES-194 (2026-10-15).
The board check (`.claude/skills/board-check/`) verifies it. Old comments are never edited.

## Titles

- Say what a reader would notice. Use plain words. Under 60 characters when you can.
- Name the problem or the result, not the fix.
- No code names, class names, or issue numbers. They go below the line.
- Sentence case. No "Bug:" prefix. The Type field says it.
- One issue, one outcome.

Good:
- Android scanner can freeze the screen while it reads text
- iOS scanner shows no hint when the camera is blocked
- Passport numbers with a filler character read back wrong

Bad:
- `MrzCameraAnalyzer` ANR on frame backlog (code name, no outcome)
- Refactor CI matrix to use reusable workflow (a fix, not an outcome)
- Docs (too vague to tell which problem)

Better CI title: "Pull requests wait too long for the iOS check".

## Description (all types)

Plain top, then `---`, then technical details. The top must make sense to someone who has never opened the code.

**Bug**
```
**Problem:** What goes wrong, in one or two sentences.
**Why it matters:** Who is hurt, and how badly.
**Done when:**
- [ ] A check anyone can run and see pass
---
**Where:** files, modules
**Repro:** numbered steps, device, SDK version
**Expected / actual:**
**Notes:** logs, suspects (mark guesses as guesses)
```

**Feature, Improvement, Upkeep, Documentation**
```
**Problem:** What is missing or poor today.
**Why it matters:**
**Done when:**
- [ ] ...
---
**Where:**
**Approach:** only if it is already chosen
```

**Process improvement**
```
**Problem:** What slows the work or goes wrong in how we work.
**Why it matters:** What it costs (time, rework, risk).
**Done when:**
- [ ] A change in the rules, hooks, CI or board that anyone can check
---
**Where:** the guide section, hook, workflow
**Approach:** only if it is already chosen
```

A raw item in New may be one line with no template. Triage is when it gets the template and its fields: a card does not enter Options without them ([how we work](how-we-work.md), "Triage").

**Decision**
```
**Question:** What must be decided.
**Why it matters:** What waits on it.
**Done when:** The choice is written here and in the ADR.
---
**Options:** each with one line of cost and benefit
**Lean:** the recommended option, and why.
**Consequences:** what gets easier, what gets harder
```

**Epic**
```
**Goal:** The result, in one sentence.
**Why it matters:**
**Done when:**
- [ ] A measurable end state
---
**In scope:** 
**Out of scope:** (with a reason each)
**Children:** list of issues, each with a size
```
An epic holds about 3 to 10 children. Check each child against the goal now and then. Move off-theme ones out.

## Outcome block (Done issues)

Write it before the pull request opens (the board refuses the move to Review without it), or before the move for a card that reaches Done with no pull request. It says what was delivered, which may be less than "Done when" asked. Add at the very top of the description, then a blank line:

```
> **Outcome**
> What changed, in one line.
> Where it shipped (PR, release).
> What was left out or follows (issue link, or "nothing").
```

Old comments stay as they are.

## Comments

Only for a decision, a result, or a blocker. Three lines at most. Start with the word: Decision, Result, or Blocked. Put the next step in the last line. A blocked card gets the `blocked` tag plus a Blocked comment with the reason. Progress logs go to commits, the PR, or the handoff. If a comment changes the plan, update the description too.

## Fields

Type (built in): Feature, Improvement, Bug, Decision, Investigation, Upkeep, Documentation, Process improvement, Epic.
A type stands for a kind of demand or a different path across the board, so the reviews can count it:
- Feature: a new capability. Improvement: an existing one gets better. Bug: shipped behaviour is wrong.
- Decision: ends in a recorded choice, no code. Investigation: an audit or study that ends in findings and follow-up cards, no code.
- Upkeep: maintenance nobody sees (dependencies, releases, repository settings). Documentation: pages and guides.
- Process improvement: a change to how the work is done. Epic: a container for other cards; it is not pulled.

"Task" is archived: cards from before 2026-11 keep it, and no new card can take it.

**Stage**: New, Options, Next, Develop, Review, Test, Staging, Done, Rejected. The columns are in [`how-we-work.md`](how-we-work.md).

**Service** (one value; empty for process work): SDK, Vulnerability response, Questions and bug reports, Contributions.

**Class of service**: Expedite, Fixed Date, Standard, Intangible.

**Goal** (one value, on every triaged card): Next release, Later. "Next release" means the work is done now; "Later" means not yet. Process work has a Goal too.

**Due Date**: only on Fixed Date cards.

**Fixed in**: the release version. CI sets it at the release; never by hand.

**Committed** and **Delivered**: when the card first entered Next or Develop, and when it first reached Done. A YouTrack workflow sets them; never by hand. Lead time is Delivered minus Committed.

**Assignee**: the worker.

Three fields say what a card is about. Each holds one value and answers one question, so a
new kind of work adds a value to one field, never a new field.

**Method** (what is read; required on product cards, empty for process work):
- MRZ: the printed MRZ text: parsing, validating, generating, recognising it, its screens and pages
- Chip: the chip: protocols, checks, the NFC or USB link, its screens and pages
- Shared: both methods, or product work that is about neither (shared types, logging, the build)

**Area** (the kind of work; required except on an epic that spans several):
- Core: logic that works on data alone, with no device, image or screen: parsing, validation, generation, protocols, checks, shared types, the shape of the public API
- Capture: getting data in from a device or an image: live camera, a photo, text recognition, the NFC link, a USB reader
- UI: the ready-made screens and what the user sees in them: layout, wording, accessibility, manual entry, the settings of a screen
- Docs: guides, API docs, examples
- Process: how work is done, rules, hooks, board
- CI: builds, checks, test infrastructure, publishing pipeline

**Platform** says where it runs (below). A chip-reading screen on iPhone is Method Chip, Area UI, Platform iOS.

Unclear cases:
- What the user sees or does in a ready-made screen is UI, also when it shows camera state. What happens with no screen is Capture.
- Needs a device or an image: Capture. Works on text or bytes alone: Core.
- A test takes the Area of the code it tests; test infrastructure is CI.
- A change to a check, a workflow or a repository setting is CI. A change to a rule people follow is Process.
- A decision takes the Method and Area of what is decided.
- A new kind of document or a new way to read gets a new Method value, decided by the owner.

**Platform** (one value):
- Android
- iOS
- JVM
- All

**Tags**: `blocked` (reason in a comment); `failure-demand` (work that exists only because earlier work was wrong or incomplete).

Card text may name roles (owner, worker), never people. The board check (`.claude/skills/board-check/SKILL.md`) looks for missing fields, missing Outcome blocks, code names in titles, and stages that contradict GitHub.
