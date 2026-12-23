# UX rules about words, each with its lock

A product handed to people without a manual lives or dies by a small set of rules checked on every
screen. Below are the rules from the reference project (steps 62, 63, 79) that are about *words on
controls and states*, each paired with the lock that holds it. Rules a test cannot judge are marked
**review** and belong in the design checklist and the gallery-frame review.

| # | Rule | Defect it prevents | Lock |
|---|---|---|---|
| 1 | **One filled primary action per screen**; the rest grey or text | two equal buttons, the user guesses | review + design-system wrappers (only one `PrimaryButton` per screen is a reasonable scan) |
| 2 | **Verb + result on a button** ("Approve · 15", "Send report", "Create repeat"); a form's primary button names its object; no "OK" | "OK" / "Create" that does not say what is created | review; voice rule banning bare "OK" in values |
| 3 | **State in words, not only colour** ("In review", "running 12 min", "Approved · 11:05") | colour-blind users and screenshots lose the state | review; the status→(word, tone) selector is one pure function, tested exhaustively |
| 4 | **Undo, not confirm** for reversible actions; the undo capsule's message says only what was done ("Approved"), the button says "Undo" | "Approved · Undo" beside an "Undo" button — the word twice | `UndoWordsTest`: no `*_undo` message contains the undo word, per locale; the button key equals the word; floor ≥ 3 messages |
| 5 | **"Are you sure?" only for the irreversible** (delete account/tenant); elsewhere a meaningful step (a short reason that reaches the other person) | confirm fatigue | review |
| 6 | **Empty screen = one sentence + one button** | a paragraph and a wall | review; gallery frames of every empty state |
| 7 | **An empty optional field is a "+ Field" chip, never a row whose value is nothing** ("No project", "Outside goals") | rows that say nothing, in every form | `EmptyFieldRowsTest`: the "value of nothing" strings are absent from every locale; a "none" key used by pickers is not read by the reading screen |
| 8 | **An inherited value names source and value** ("Same as workspace · AI advises") | "Default" that hides what the default is | the wording function's `rowValue`, unit-tested per layer |
| 9 | **A summary sentence before the button** of a form with three or more linked fields ("Dishes: Sam and Alex in turn, every day at 19:00. Today — Sam.") built from base-form parts, no verb agreeing with a name; more than three names → "Sam, Alex and 2 more" through plurals | a form whose result the user cannot predict | pure summary builders (`seriesSummary(...)`) tested in every locale for each combination |
| 10 | **No stubs** ("coming soon") | promises in the space of real features | voice rule over the values |
| 11 | **Power paths are invisible to novices**: keyboard hints only on wide windows, in words or drawn keys, never `⌘ ↩ ⌫` glyphs | tofu on canvas, clutter on phones | `KeyHintsWideOnlyTest` (hint rows read only under a width check); `ResourceKeysTest` (no `So` glyphs) |
| 12 | **A screen never reads the server's message text** | a log phrase edited on the server changes what a user sees | `ErrorReasonTest` (no `info.message` reader; `KNOWN_*` empty, exact equality) — [`ktor-api-contract`](../../ktor-api-contract/SKILL.md) |
| 13 | **A screen's name is its category of work** ("Schedule"), not a list of examples ("Chores and habits"); examples belong in the empty state | names that break when a third kind arrives | review |
| 14 | **First-time hints open no doors**: one per screen, dismissed with one word, never the only path to a feature | features reachable only by a hint the user dismissed | `HintRulesTest` ([`compose-design-system`](../../compose-design-system/references/first-time-hints.md)) |

Each scan has a floor (values found ≥ N, files found ≥ M) — the same vacuity guard as every other
convention test.

*Evidence:* family-planner `docs/40-frontend/ui-ux-principles.md` (nine rules of step 62, five of
step 63, seven of step 79), ADR 0091/0092, `UndoWordsTest` (step 65: the capsule drew "Undo" twice),
`EmptyFieldRowsTest` (79.6), `SummarySentence` (79.7), `ErrorReasonTest` (76).
