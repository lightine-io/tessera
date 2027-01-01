# How we work on Tessera

The rules for day-to-day work. Short on purpose: what to do, not why.
The why: [ADR-028](https://lightine.youtrack.cloud/articles/TES-A-154) (internal KB). Where the two differ, this guide wins and the record is amended.
In use since 2026-10-31; the rollout continues under TES-215.

## Roles

| Role | Who today | Does |
|---|---|---|
| Owner | The maintainer | Triages New, orders Options, refills Next, rejects items, confirms vulnerabilities, makes decisions, does device QA on real devices, pushes the signed release tag |
| Worker | The maintainer, or one AI session | Pulls from Next and takes the item to Done |
| Flow manager | The owner; at each Kanban meeting the worker in the session runs it | Watches the flow: aging, blocked items, limits |

- Each worker has their own Develop slot. Each AI session counts as one worker. Only one AI session works board items at a time, unless the owner starts more.
- With a second person: the card names the assignee; a pull request is reviewed by someone other than its author. The owner role stays with one person. The limits on Next, Review and Test stay board-wide.
- "Tell the owner" means: one sentence in the current session; if the owner is not in the session, a comment on the card.

## The board

YouTrack project TES, board TES. GitHub shows the code and the pull requests; CI moves cards when a pull request opens, merges or ships.

| Column | Holds | WIP limit | Leave when | Goes to |
|---|---|---|---|---|
| New | Anything, one raw line, untriaged | none | The owner triages it and the card is complete (see Triage) | Options or Rejected |
| Options | Triaged, not promised. Field "Goal": Next release or Later | none | The owner pulls it into Next | Next or Rejected |
| Next | Committed, in order. The entry to Next is the commitment point | 3 | A worker takes it | Develop |
| Develop | In progress | 1 per worker | A pull request is open, its checklist is done and the card has its Outcome block (a Decision: recorded) | Review (a Decision: Done) |
| Review | Pull request open | 2 | Required checks are green and it is merged | Test if labelled `device-qa`; else Staging if it ships to users; else Done |
| Test | Merged, needs device QA | 2 | Device QA passed and is recorded on the card | Staging |
| Staging | Merged, waits for a release | 8 | Released | Done |
| Done | Delivered: released (ships to users), merged (ships nothing), or recorded (a decision) | | | |
| Rejected | Not doing it, with a reason. Only the owner rejects | | | |

WIP limits are first guesses; change them at a review. Blocked cards still count toward their column's limit. When Staging reaches 8, plan a release.

## The card

Type, service (SDK, vulnerability response, questions and bug reports, contributions), class of service, goal, platform, assignee, area (optional); a due date for Fixed Date items; the `blocked` tag with the reason in a comment; a "depends on" link when it waits for other work; a failure-demand flag when the work exists only because earlier work was wrong or incomplete; "Fixed in" (set by CI); "Committed" and "Delivered", the dates a card first entered Next or Develop and first reached Done (set by a YouTrack workflow, never by hand). The board shows how many days each card has been in its column.

## Start of every session (Kanban meeting)

For a session that takes board work. A question or a small direct request needs no meeting.

1. Read the board from right to left: Staging, Test, Review, Develop, Next.
2. For each item, ask: what keeps it from moving? Clear that first. Raise any item that has been more than 14 days in Next, Develop, Review or Test.
3. Read open GitHub issues, outside pull requests and Dependabot alerts. Each new one becomes a card in New with a link back (security reports: see Vulnerabilities). Reply on GitHub within 7 days; close the GitHub issue when its card is Done or Rejected.
4. If New holds cards, prepare them for the owner (see Triage).
5. If Next holds fewer than 3 items, tell the owner.
6. Only then pull new work.

If the owner is not in the session, the worker holds the meeting alone and leaves blockers as comments on the cards.

CI counts part of this every Monday (`board-check.yml`): the column limits, cards with no change for 14 days in Next, Develop, Review or Test, triaged cards with an empty Type, Platform, class of service, Goal, Method or Area, Done cards with no Outcome block, and the share of process work since the last release. It fails when a limit, the aging rule or the required content is broken. A red run of `check.yml` on main opens a GitHub issue by itself (`main-red-alert.yml`), so step 3 of the meeting sees it; the issue closes when main is green again. Its log shows card ids and numbers only, because the board is private and the repository is public. A run whose only failures are macOS jobs GitHub cancelled for lack of a runner is re-run once by itself (`runner-retry.yml`) and opens an issue only if the re-run is red too. Which checks a pull request runs depends on the files it changes: [`git-workflow.md`](git-workflow.md) ("What runs when").

## Triage

A card leaves New complete, or it stays in New. The [triage skill](skills/triage/SKILL.md) is the gate.

- Whoever writes a card sets what is a fact: Type, Platform, Service, Method and Area.
- At triage the session reads the whole board and proposes for each new card: duplicates, related cards, the parent, the description in its template, the `failure-demand` tag, and a class of service and Goal with a reason.
- The owner decides: Options or Rejected, the Goal, the class of service, the place in Options.
- The session writes what the owner accepted and moves the card last.
- A card that reaches Done without a pull request gets its Outcome block before the move.
- The board sync follows only main-repository pull requests. A card whose work merged only in tessera-swift is moved by hand, with its Outcome block: to Staging when it ships to users (code or doc comments in the package), so the release step sets its "Fixed in"; to Done when it does not (CI, samples, repository settings).
- The board itself refuses a move with required content missing (`.claude/youtrack/triage-gate.js`). When the automation's move is refused, the card stays where it was and the pull request's `Board · card follows the pull request` check shows a warning: add what is missing and move the card by hand.

## Pulling work

1. Expedite first (top lane).
2. Then Fixed Date items in Next, nearest date first.
3. Then Standard, from the top of Next.
4. Intangible items are pulled when no Standard item is in Next, and at least one in every five items pulled into Develop is Intangible (count the last five pulls; expedite items and blockers do not count as pulls). This rule may put an Intangible item ahead of Standard.

The owner fills Next from Options for the goal Next release first; items with the goal Later are pulled only when no Next release item is left in Options. The goal keeps its name across releases; what a release aims at is written on its release card. Every triaged card has a Goal, process work included. A card that enters Next or Develop gets the goal Next release; the board sets it (`.claude/youtrack/commit-goal.js`).

Finish before starting. Pull only into a free Develop slot, except for the two cases marked "over the limit".

If Next is empty: tell the owner, clear blockers, and stop. Do not pull from Options yourself.

## Classes of service

| Class | When | What to do |
|---|---|---|
| Expedite | Users are harmed now: a broken release, or a vulnerability the owner has confirmed | Over the limit: start at once, pause current work (mark it blocked "paused for expedite"). One expedite at a time: a second one waits at the top of the lane, the owner sets the order, and the first is never paused for it. Merging an expedite fix triggers a release at once. Targets: a critical defect released within 2 weeks; a vulnerability per the section below |
| Fixed Date | A date after which it is too late: dependency upgrades (1 April, 1 October), new Android, iOS or Xcode versions, credential rotation | The card carries the due date. The notice is the day the card is created: at the strategy review for known dates, when CI opens the dependency-upgrade issue, or when a vendor announces a version. On notice the owner puts the card into Next. It must be done before the due date. A missed date is raised at the next review; it stays Fixed Date |
| Standard | Needed for the current goal | Top of Next first |
| Intangible | Value not visible at once: upkeep with no date, process improvement, cleanup, documentation polish | The one-in-five rule above |

## During work

- **A finding that does not block the current item:** write one line in New, tell the owner, carry on.
- **A finding that blocks the current item:** create its own item and put it in Develop (over the limit by one). Mark the current item blocked with the reason. Finish the blocker, then go back.
- **A correction from the owner about the current item:** apply it now, and note it as a comment on the card.
- **A correction about how we work in general:** follow it for the rest of the session, and write it in New as a process improvement (class Intangible). It binds later sessions only once it is in this guide.
- **Blocked by something outside, including waiting for the owner:** mark the card blocked with the reason and tell the owner. It keeps its slot. If your slot is full and everything you hold is blocked, stop and say so; do not pull more.
- **Waiting for other work** (for example a tessera-swift change, a main-repo release, or an outside change): add a "depends on" link and the `blocked` tag with the reason.
- Move the card when the work happens, not later.

## Device QA

- Emulator first. When an emulator or simulator can fully test the change, the session tests it there and records the result on the card; no real device is needed.
- Only what a real device alone can show goes to device QA on a real device, done by the owner: for example a live camera, NFC, or hardware an emulator lacks. The card says why the emulator is not enough.
- A pull request that needs real-device QA gets the `device-qa` label; after the merge it sits in Test.
- No device available: the item stays in Test, marked blocked.
- Test is full (2): do not merge more `device-qa` pull requests until one leaves Test.
- Merged code ships with the next release even if its card is still in Test. So a release goes out only when Test is empty, or when the owner accepts the open Test cards in writing on the release card.

## Decisions

A Decision item (class Standard) leaves Next when a worker takes it. In Develop: write the options and a recommendation on the card, mark it blocked "waiting for the owner", and tell the owner. The owner decides, at the latest at the next Kanban meeting the owner attends. Record the decision (an ADR, architecture decision record, in the internal KB), then Done. No pull request.

## Releases

- Decide to release (delivery planning) when a goal is reached, when Staging reaches 8 items, when 10 weeks have passed with no release (the limit is 3 months; CI opens a reminder issue then, `release-reminder.yml`), or at once after an expedite fix is merged.
- Check Test first (see Device QA).
- The owner pushes the signed tag. The release workflow publishes. CI sets "Fixed in" on every released card and moves it to Done.
- Public KB pages for the release are published by the owner at the release.

## Vulnerabilities

Follow [SECURITY.md](../SECURITY.md): it holds the reporting channel and the response times we promise. Our internal target, not a promise to reporters: fix a medium or higher issue within 60 days. The owner confirms a report. Until a fix ships, the details stay in the private advisory; the card on the board carries no exploit detail and nothing goes to a public GitHub issue. The fix itself is Expedite.

Dependency alerts (Dependabot) are read at the Kanban meeting. An alert in a shipped dependency becomes a Fixed Date card due 60 days after the alert; one in a build-only or test-only dependency is Intangible, or dismissed with a recorded reason.

## Reviews

| Review | When | Covers |
|---|---|---|
| Service delivery review and retrospective | After every release | The flow: lead time from Next to Done (Delivered minus Committed), items delivered, WIP, blocked and aging items, and the blocked reasons counted by kind; the fitness thresholds ([design](https://lightine.youtrack.cloud/articles/TES-A-175), step 1, internal KB); the health indicators, counted from the board: share of PRs that are process work (30% or less), share of new issues that are failure demand (20% or less), stage changes recorded on the day (90% or more), owner corrections per session from the card comments (0 to 1); what to change in these rules. It ends with one concrete action to improve the flow, written in New |
| Strategy review | When a goal is reached | The next goal; the Fixed Date cards for the coming months |

## Changing these rules

Anyone may propose a change at any time: write it in New as a process improvement. A change takes effect when the owner accepts it and it is written into this guide; it is checked at the next review.

## Words

- **WIP**: work in progress; the limit on how many items a column holds.
- **Commitment point**: the entry to Next. Before it nothing is promised.
- **Triage**: deciding where a New item goes: Options or Rejected.
- **Blocked**: a card that cannot move; it carries the reason in a comment.
- **Paused**: blocked because an expedite item took the worker.
- **Fits**: the first item in the pull order that is in Next and not blocked.
- **Process work**: work on the way of working (rules, CI, board, AI setup), not on the product.
- **Expedite lane**: a row across the top of the board for Expedite items.
- **ADR**: architecture decision record, one page per decision in the internal KB.
- **`device-qa`**: the pull request label for work that needs a check on a real device.
- **`no-changelog`**: the pull request label for work that ships nothing to users.
- **Fixed in**: the card field with the release that shipped the item; CI sets it.
- **Failure demand**: work that exists only because earlier work was wrong or incomplete.
