---
name: the-mine-and-locks
description: Use when writing or executing a step plan (hardening pass, protection, audit trail, erasure/export, a flipped transaction default, schema rebuild) whose worst failure is silent — build green, obvious test green, the thing that matters missing. Profile the mine and why the codebase is blind to it, list the ways an executor (human or AI agent) would ship it, give each way a named lock (real-DB test, route test, fitness/source scan, catalogue census, closed inventory, process lock), write locks first in stage x.1 against today's code — guards green, demanding locks as xtest/@Disabled PENDING(x.k), read by name so they compile — prove each red by meaning (not by a missing table) on a broken or naive implementation, switch on without editing assertions, close with no PENDING left. Covers preserving vs demanding locks, pairs (stranger refused / own not; nothing left / neighbour intact), floors and beacons against vacuous passes, red-proof lines in notes, unnamed ways left to a hostile re-check. Kotest/JUnit.
metadata:
  version: "1.0.0"
  requires: "doc-first-agentic-workflow, kotlin-testing-strategy, architecture-fitness-tests"
  project-types: "any-project-built-with-ai-agents"
---

# The Mine and Its Locks

## When to use

A step is about to add something whose absence nobody would notice: a refusal that must be
remembered, data that must be gone, a write that must survive a rollback, a limit that must not
lock out the rightful user. Ordinary tests are written next to the code, by the same hand, about the
happy half — and they stay green when the point of the step is missing. Use this skill when you
write the plan for such a step, when you execute its first stage, and when you close it.

## Model

```
profile ──▶ ways to break (3–6) ──▶ one lock per way ──▶ stage x.1: tests only
  "green build, green obvious test,      │                    guards green, demanding locks PENDING(x.k)
   missing thing; why we are blind"      │                    each proven red BY MEANING, numbers in notes
                                         ▼
                            stage x.k builds the thing ──▶ xtest → test, assertions untouched, green
                                                                  │
                            close: grep PENDING(x. = 0 ──▶ hostile re-check hunts the UNNAMED ways
```

| Term | Meaning |
|---|---|
| **mine** | the one defect the step is most likely to ship silently; named, profiled, locked first |
| **way** | a concrete implementation an executor could plausibly write that ships the mine |
| **lock** | a named test (or a closed inventory, or a process step) that is red when a way is taken |
| **guard** | green today; pins the baseline the lock relies on and proves the lock is not vacuous |
| **pair** | the opposite answer of the same protection: "one's own is not refused", "the neighbour is intact" |
| **demanding lock** | red today by meaning, waits as `PENDING(x.k)` for the stage that builds the thing |
| **preserving lock** | green today, must stay green through a change; proven red by simulating the naive change |
| **floor / beacon** | a number counted *before* the assertion of absence; a planted unique marker that makes absence observable |

## Hard rules

- ❌ **Never leave the mine as a paragraph.** A profile without named tests fails nothing; the
  executor reads it, agrees, and ships the defect. Every way gets a lock with a test name, a type and
  a place. *Lock:* the plan's ways × locks table has no empty cell
  ([`templates/mine-section.md`](templates/mine-section.md)).
- ❌ **Never write the profile without "why we are blind".** "The build is green" is true of every
  defect; the profile names the structural reason nothing here would catch it: fakes without
  transactions, tests counting rows under the tenant's own RLS context, refusal tests that pass when
  everybody is refused, tests walking a list from the plan instead of the catalogue. That reason
  picks the lock's *type*. → [`references/profiling-the-mine.md`](references/profiling-the-mine.md)
- ❌ **Never write the locks after the code.** A test written with its implementation is green for
  the wrong reason as often as for the right one. Stage x.1 is tests only, against today's code, and
  touches no production file. *Evidence:* every step 76–81 of the reference project; the stage
  notes say "production code not touched".
- ❌ **A lock that is red only because a table, class or column does not exist proves nothing.** It
  turns green the moment an empty table appears. Prove it red **by meaning**: run once with a
  temporary scaffold (create the table/column in the test, then remove the edit) and record the
  meaningful failure ("rows: [] expected one Refused row"). *Evidence:* 80.1, 81.1 second runs.
- ❌ **Never assert absence without first counting presence.** "No rows left", "no file names the
  port", "no route unaudited" are green on an empty walk. Every lock that asserts absence has a guard
  with **floors** taken from the inventory (tables ≥ 50, columns ≥ 120, matches before ≥ 200) and,
  for words or values, **beacons** planted in every place they could survive. Numbers go to the
  stage notes. → [`references/beacons-and-floors.md`](references/beacons-and-floors.md)
- ❌ **Never test a protection by its refusal alone.** "A stranger is refused" is green when everyone
  is refused. Every protection has a **pair**; every erasure has "the neighbour is intact" and
  "the skeleton that must stay is intact"; every rollback lock has its keep-writes twin. Acceptance
  counts them: pairs ≥ refusals. *Evidence:* step 78 mine "a protection that locked out its own";
  close table ~151 refusals / ~160 pairs.
- ❌ **The switching stage never edits a lock's assertion.** It turns `xtest` → `test` and removes the
  `PENDING` marker; if an expectation must change (a status code differs, a column is renamed), that
  is a plan correction with a reason in the notes, not a fix. Changing the expectation to make red
  green is itself a way to break the mine — name it in the ways list. *Evidence:* step 76 way 4.
- ❌ **Never close with a `PENDING` left.** Close acceptance includes `grep -rn "PENDING(x\."` → 0; a
  lock still waiting is a lock never on.
- ✅ **Locks compile before the thing exists.** They read what a later stage creates **by name**
  (`Class.forName`, a table name in raw SQL, a file path, a node text in the routing tree) and call
  the future feature through one **seam function** in the test file whose body today is "the nearest
  thing the product does"; the building stage changes only that body.
- ✅ **Each lock is proven red, one line per lock in the stage notes**: the commit, the break, the
  failure message. A lock that cannot be broken today (nothing to break yet) carries its exact
  red-proof recipe in x.1 notes and is proven on the building stage. A pre-existing test that goes
  red in the red run is evidence too — record it. → [`references/red-proof.md`](references/red-proof.md)
- ✅ **Prefer locks that grow by themselves**: walk the catalogue (`pg_catalog`, the live routing
  tree, the source tree, reflection over a port), not the plan's list; compare closed lists by exact
  equality so a new item is red until decided ([`architecture-fitness-tests`](../architecture-fitness-tests/SKILL.md)).
- ✅ **One manual check per mine**, named as a scenario item ("three refusals and the screen shows
  three rows"; "`SELECT` by the ids as superuser and `ls` the storage folder") — the one thing the
  automated locks cannot see (a real browser, a real stand).
- ✅ **The locks cover named ways only.** Before close, a fresh-context adversarial re-check hunts the
  unnamed ways; each finding becomes a test proven red, then the fix, then its pair
  ([`hostile-recheck`](../hostile-recheck/SKILL.md)). *Evidence:* step 81 — five locks green, two
  re-checks still found twelve defects at neighbouring doors.

## Templates

| File | What |
|------|------|
| [`templates/mine-section.md`](templates/mine-section.md) | the plan section: profile, why blind, ways, ways × locks table, pairs, floors, manual check |
| [`templates/locks-stage.md`](templates/locks-stage.md) | stage x.1 file: scope, inputs from the inventory, executor notes (tests table, numbers, red proofs, what the building stage switches on) |
| [`templates/MineLocksTest.kt`](templates/MineLocksTest.kt) | Kotest spec: guard with floors, demanding lock by name as `xtest` `PENDING(x.k)`, pair, seam function, red recipe in KDoc |

## References (load on demand)

- [`references/profiling-the-mine.md`](references/profiling-the-mine.md) — finding the mine, the blind-spot catalogue, choosing among candidates, mine vs risks, four worked profiles.
- [`references/ways-and-locks.md`](references/ways-and-locks.md) — enumerating ways (implementation, omission, future change, executor behaviour), lock types, preserving vs demanding, pairs, acceptance counts, unnamed ways.
- [`references/red-proof.md`](references/red-proof.md) — red by meaning, scaffolds, naive implementations, deferred proofs, the notes line, switching on, close greps.
- [`references/beacons-and-floors.md`](references/beacons-and-floors.md) — empty-guard numbers, beacons, neighbour and skeleton, where the numbers come from.

## Variants / open decisions

- **Size.** A small step may use the one-sentence form ("the defect + the test that proves its
  absence"); a step that adds a protection, an erasure or flips a default uses the full form.
- **Marker.** `xtest` + `[PENDING(x.k)]` in the name + `// PENDING(x.k)` above (Kotest);
  `@Disabled("PENDING(x.k)")` (JUnit). A fitness test that fails the build on a `PENDING` whose stage
  is already done is possible; the reference project used a close grep.
- **Red-proof mechanics** (how to break the guard minimally, KDoc recipe) live in
  [`kotlin-testing-strategy`](../kotlin-testing-strategy/references/red-on-broken.md); test forms
  (wall walk, fault injection, census) in its `security-boundaries.md`. This skill decides *which*
  tests a plan owes and *when*.

## Related

- [`doc-first-agentic-workflow`](../doc-first-agentic-workflow/SKILL.md) — where the mine sits in a step plan ([`step-plans.md`](../doc-first-agentic-workflow/references/step-plans.md)); stage x.1; the close stage ([`owner-questions-and-close.md`](../doc-first-agentic-workflow/references/owner-questions-and-close.md)).
- [`kotlin-testing-strategy`](../kotlin-testing-strategy/SKILL.md) — guard / lock / pair, red-on-broken, by-name reading.
- [`architecture-fitness-tests`](../architecture-fitness-tests/SKILL.md) — scans, ratchets, vacuity guards used as locks.
- [`hostile-recheck`](../hostile-recheck/SKILL.md) — the unnamed ways.
- Domain examples: [`audit-journal-at-the-door`](../audit-journal-at-the-door/references/locks.md), [`tenant-data-lifecycle`](../tenant-data-lifecycle/references/erasure-census.md), [`security-hardening-baseline`](../security-hardening-baseline/references/protection-locks-out-its-own.md) (a protection that locked out its own — the worked example of a pair).

## Apply this skill

Step-by-step → [`USAGE.md`](USAGE.md).

## Verify

Walk through [`checklists/mine-checklist.md`](checklists/mine-checklist.md).

## Evidence

family-planner steps 76 (a flipped rollback default that silently stopped keeping writes), 78 (a
protection that locked out its own), 80 (data that outlived the tenant where no query looks), 81 (a
journal that does not remember refusals): each with five ways, five locks written in x.1 against
today's code, `PENDING(x.k)` markers, red proofs in `x.1-mine-locks.md`, floors and beacons in the
notes, and a hostile re-check at close.
