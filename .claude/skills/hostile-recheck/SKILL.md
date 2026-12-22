---
name: hostile-recheck
description: Use before closing a step (feature slice, hardening pass, refactoring of a safety mechanism) that adds or changes a protection, access check, audit trail, erasure, privacy boundary, budget or rollback rule — especially when AI coding agents (Claude Code sub-agents, Codex, Junie) wrote the code and every test is green. Covers the adversarial re-check by a second agent in a fresh context without the executor's notes, same model tier as the orchestrator, prompts written verbatim into the step plan ("assume the author was wrong; find where X does not hold; separately, a bypass; answer only what reproduces — file:line and a three-line scenario; an empty answer is allowed"), lenses from the mine, risks, attacker personas and earlier findings, two parallel disjoint lenses, review re-play, inventory refutation, orchestrator triage (fix, owner question, reject with the rule it breaks, by design pinned) and closing each finding red-first with a paired Kotest test named by finding id.
metadata:
  version: "1.1.0"
  requires: "doc-first-agentic-workflow, kotlin-testing-strategy"
  project-types: "any-project-built-with-ai-agents"
---

# Hostile Re-check

## When to use

A step is built: stages done, locks green, the gate green, the executor's notes explain why every
risk is covered. That is exactly when the step's remaining defects are invisible to everyone who
built it — the locks test the ways of failing **the author imagined**. A hostile re-check is a second
agent that did not build it, told to assume the author was wrong, looking for the ways nobody
imagined.

Run one before closing any step that adds or changes a protection (access, authority, ceilings,
budget), an audit trail, an erasure or export, a privacy boundary, or a rule about what survives a
refusal. For other steps it is optional; skipping it on such a step is a **recorded waiver**, never
a silence.

The mine this skill defuses: **a step closed on green locks with a defect in a path the locks never
looked at.** In the evidence project, four re-checks after "done" steps returned 3, 8, 3 and 12
reproducible findings — every one with all locks of its step green.

## Model

```
plan (stage x.0)          prompts written VERBATIM in the plan; lenses named; acceptance item
     │
stages x.1 … x.N-1        built, locks green, gate green
     │
close (x.N)  ── 1–2 × re-checker ── fresh context · senior tier · no notes · disjoint lenses
                   │  answers: file:line + 3-line scenario per finding, or nothing
                   ▼
             orchestrator triage:  fix │ owner question │ reject (rule it breaks) │ by design (pinned)
                   │
             fixer: test named by finding id ─ proven red on today's code ─ fix ─ pair green ─ gate
                   │
             close note §"hostile re-checks" + run log: every finding, its fate, its red line
```

## Hard rules

- ❌ **Never give the re-checker the executor's notes, the run log or a summary of "what was done".**
  Give the *promise* (the plan, or the review the step executes) and the *code*. Notes are the
  author's reasons for believing it works; a reviewer who reads them argues from them and confirms.
  When the step executes a review, give the review and not the plan — the plan is already the
  author's reading of the review. *Mine:* a re-check that returns "looks correct" because it
  inherited the author's blind spot. *Lock:* the brief is a closed list of input files.
  *Evidence:* sub-agent rule "the reviewer never sees the executor's reasoning" (steps 76–81); step
  78 re-check got the review + code, no plan.
- ❌ **Never run it on a cheaper model or in the executor's context.** Same tier as the
  orchestrator, a new context. A junior model returns plausible noise or nothing; the executor's
  own context cannot unsee its decisions.
- ❌ **Never write the prompt at close time.** It is written **verbatim** in the plan with the lenses,
  before any code exists, so it asks what the plan promised — not what the code happens to do.
  The close stage only fills file paths. → [`templates/recheck-prompts.md`](templates/recheck-prompts.md)
- ❌ **Never accept prose.** The answer is "only what reproduces: `file:line` and a three-line
  scenario"; **an empty answer is allowed** and says so in the prompt. Without the permission the
  agent invents findings to satisfy the request; without the form, findings cannot be triaged or
  turned into tests.
- ❌ **The re-checker never fixes.** It reports; the orchestrator decides each finding; a separate
  executor fixes. A re-checker that fixes also re-decides closed plan decisions, and its fixes have
  no red proof.
- ❌ **Never close a finding without a test proven red on today's code.** Write the test, remove the
  fix temporarily (one or two lines, from a copy), see it fail with a message that names the
  defect, restore the fix, see it green. Record the failure line. Where a protection is concerned,
  add the **pair**: refused/allowed, nothing left/neighbour intact. *Mine:* a "fix" that changed
  nothing, with a test green for the wrong reason.
  ([`kotlin-testing-strategy` red-on-broken](../kotlin-testing-strategy/references/red-on-broken.md))
- ❌ **Never drop a rejected finding silently.** "Rejected" names the rule or decision the change
  would break (an ADR, a plan principle); "by design" gets a test that pins the observed behaviour.
  An unrecorded rejection is found again by the next re-check and costs the same twice.
- ✅ **One lens per re-check, two re-checks when the step has two promises.** A lens is one property
  ("a refusal leaves a row", "nothing of an erased dependant survives") with 4–6 concrete ways it
  could fail, plus one **"Separately:"** hunt for a bypass or a second promise. Disjoint lenses run
  in parallel. One broad "find security bugs" prompt finds the obvious only.
  → [`references/lenses.md`](references/lenses.md)
- ✅ **Lenses come from four sources**: the mine's "ways to break it", the plan's named risks, the
  attacker personas of the last security review, and **earlier re-checks' findings and deferred
  owner questions**. A deferred class comes back: "authority read from the token" was fixed only on
  grant routes in one step and re-found on two other routes three steps later.
- ✅ **After a "one function decides" refactor, the lens is the side doors.** The step that
  introduces a single rights function, a single access check or a single read window removes the
  copies it knows. The re-check hunts for the copies it did not know about:
  - a side effect that changes status through another use-case (a timer that "takes into work");
  - a move that is really an action (drag to Done);
  - a generic by-id route over a sub-resource (`/conversations/{id}` next to `/tasks/{id}/thread`);
  - a second facts builder that leaves out an input (the clock);
  - a hot read the review did not name.

  Ask for these by name in the "Separately:" part of the prompt. Evidence: family-planner step 124,
  four rights findings and four unbounded reads, all of this shape.
- ✅ **Ask for coverage, and send a partial answer back.** The answer ends with "checked without a
  finding: …" and "not checked: …". A non-empty "not checked" goes back to the same re-checker
  with that list before triage. Evidence: the step 124 lens 1 returned two findings and a list of
  unchecked use-cases; the second pass over that list found two more.
- ✅ **Fix the class, not the instance — or name the remainder.** For every accepted finding ask
  "where else does this shape occur?"; fix all, or record the unfixed remainder as an owner question
  naming its places.
- ✅ **Test names carry the finding id** (`"NN.N B3: …"`, `"NN.N B3 pair: …"`), so a red build
  points at the close note, and the close note cites the tests.
  → [`templates/RecheckFindingsTest.kt`](templates/RecheckFindingsTest.kt)
- ✅ **The plan's acceptance has the item**: "the re-check returned an empty answer, or every finding
  is closed by a red-proven test or recorded as an owner question".
- ✅ **Run it on the final code**: after the last build stage, before the close stage's scenario and
  acceptance numbers, so the fixes are inside what acceptance measures.

## Kinds of re-check

| Kind | Input | Asks | Evidence |
|------|-------|------|----------|
| **Step lens** | plan + code (+ schema) | "assume the author of X was wrong; find where X does not hold; separately …" | steps 80, 81 (two lenses) |
| **Review re-play** | security review + code after its fixes | "re-play each high/medium scenario assuming the fix is wrong; separately, a bypass" | step 78 |
| **Inventory refutation** | an inventory/classification + code | "refute the classification: for each item find the case it got wrong" | step 76 (rollback classes) |

Prompts for all three: [`templates/recheck-prompts.md`](templates/recheck-prompts.md).

## Templates

| File | What |
|------|------|
| [`templates/recheck-prompts.md`](templates/recheck-prompts.md) | the three prompts verbatim with slots, filled examples, the sub-agent brief wrapper |
| [`templates/triage-table.md`](templates/triage-table.md) | the orchestrator's triage table and the close-note section |
| [`templates/RecheckFindingsTest.kt`](templates/RecheckFindingsTest.kt) | Kotest: one test per finding by id, pairs, a fail-half-way delegate, the "to see it fail" line |

## References (load on demand)

- [`references/lenses.md`](references/lenses.md) — choosing lenses, the "Separately" clause, a catalogue of lenses with the defects they found.
- [`references/running-and-triage.md`](references/running-and-triage.md) — inputs, tier, parallelism, verifying a finding, the four fates, red-first fixing, recording, waivers, what the evidence runs returned.

## Variants / open decisions

- **A second round** after fixes (re-check the fixes with the same lens). The evidence project never
  ran one; the fixes were held by red-proven tests instead. Worth it when fixes touched more than
  the findings' own lines.
- **A human re-checker** instead of an agent: same input rules, same answer form.
- **Severity** in the answer (high/medium/low) is optional; the orchestrator re-ranks anyway.
- **Running the scenario** (curl on a local server) is the close stage's job, not the re-checker's;
  the re-checker reads. A finding the scenario produces gets an id in the same list (`D-1`).

## Related

- [`doc-first-agentic-workflow`](../doc-first-agentic-workflow/SKILL.md) — step plans, the close stage, orchestrated runs, the run log, DoD item "hostile re-check or waiver".
- [`the-mine-and-locks`](../the-mine-and-locks/SKILL.md) — the mine and its locks; the re-check looks where the locks don't.
- [`kotlin-testing-strategy`](../kotlin-testing-strategy/SKILL.md) — red-on-broken, paired tests, security-boundary test forms.
- [`security-hardening-baseline`](../security-hardening-baseline/SKILL.md) — the attacker-persona review a review re-play takes as input; the security re-check with its bypass hunt is [`hardening-step.md` §6](../security-hardening-baseline/references/hardening-step.md).
- [`doc-first-agentic-workflow` → owner-questions-and-close](../doc-first-agentic-workflow/references/owner-questions-and-close.md) — where a finding that becomes an owner question is recorded.
- [`audit-journal-at-the-door`](../audit-journal-at-the-door/SKILL.md), [`tenant-data-lifecycle`](../tenant-data-lifecycle/SKILL.md) — areas whose re-check findings are recorded in their references.

## Apply this skill

Step-by-step → [`USAGE.md`](USAGE.md).

## Verify

Walk through [`checklists/recheck-checklist.md`](checklists/recheck-checklist.md).

Evidence: family-planner `plans/step-76-before-the-first-row.md` (sub-agent rules; 76.7 refutation),
`step-78-the-door-that-locks.md` + `step-78/78.11-close.md`, `step-80-the-family-that-leaves.md` +
`step-80/80.7-close.md`, `step-81-what-a-family-may-know-and-take.md` §"Саб-агенты" +
`step-81/81.9-close.md` §7, `reviews/2026-10-06-security-review.md`, `ErasureRecheckTest`.
