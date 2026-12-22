# Usage — Hostile Re-check

The re-check is planned with the step and run at its close. Order matters: the prompt exists before
the code, the fixes have red proof before they are written.

## 0. Decide whether the step needs one

Yes if the step adds or changes a protection (access, authority, ceilings, budget), an audit trail,
an erasure or export, a privacy boundary, or what survives a refusal (rollback rules). Otherwise
optional. If "no" for such a step, the plan says why — that line becomes the waiver.

## 1. Write the lenses into the plan

In the plan's "Sub-agents" section (see [`doc-first-agentic-workflow`](../doc-first-agentic-workflow/templates/step-plan.md)):

1. List the step's promises. One promise of one shape → one lens; two of different shapes (a journal
   and an erasure boundary) → two lenses, A and B.
2. For each lens, write 4–6 **ways it could fail**. Start from the mine's "ways to break it"
   ([`the-mine-and-locks`](../the-mine-and-locks/SKILL.md)), add the plan's named risks, then
   **re-read the previous steps' re-check findings and deferred owner questions** in this area — a
   class fixed partly comes back. Catalogue: [`references/lenses.md`](references/lenses.md).
3. Add a **"Separately:"** clause per lens: a bypass (a neighbouring route/use-case without the new
   check — think as the attacker persona with the most new reach in this step) or the step's
   second promise.
4. Pick the kind and its input: step lens (plan + code), review re-play (review + code, no plan),
   inventory refutation (inventory + code).
5. Copy the prompt **verbatim** from [`templates/recheck-prompts.md`](templates/recheck-prompts.md)
   and fill it. Keep the four fixed sentences.
6. Add the row to the sub-agents table (`x.N | 2 × general: hostile re-checks | fresh context,
   parallel`) and the acceptance item ("empty answer, or every finding closed by a red-proven test
   or recorded as an owner question").

## 2. Build the step

Nothing re-check-specific — except: do not "pre-answer" the lenses in the notes. The notes are not
the re-checker's input; the tests are what holds.

## 3. Launch at close

After the last build stage, with the gate green:

1. Build the brief from [`templates/recheck-prompts.md`](templates/recheck-prompts.md) §"The brief":
   files to read, files **not** to read (stage notes, run log, the step's commit messages), the
   prompt, the answer form, id prefix.
2. Launch each re-checker as a new sub-agent (or session) of the **same tier as the orchestrator**.
   Parallel if two lenses. Read-only tools if the harness allows.
3. Keep their answers verbatim.

## 4. Triage

For every finding ([`references/running-and-triage.md`](references/running-and-triage.md) §4):

1. Open each `file:line`, trace the scenario. Does not trace → "not reproduced", one line why.
2. Give it a fate: **fix** · **owner question** · **reject** (name the rule it would break) ·
   **by design** (a test will pin it).
3. For fixes, ask "where else does this shape occur?" — fix the class or name the remainder.
4. Write the scratch table ([`templates/triage-table.md`](templates/triage-table.md)) as you go.

## 5. Fix, red first

Hand the triage table (not the re-checker's reasoning, not the stage notes) to a fixer of the
senior tier. Per finding:

1. Test named by the id, at the layer of the defect
   ([`templates/RecheckFindingsTest.kt`](templates/RecheckFindingsTest.kt)).
2. Red on today's code — the fix absent or removed by one or two lines; copy the failure message.
3. The fix, for the whole class.
4. The pair for a protection.
5. A "by design" finding gets a test pinning the behaviour.
6. Old tests that turn red because the answer is now honest: fix their fixtures, never the assertion.

Then one gate run, output to a file.

## 6. Record and close

- Close note: section "Hostile re-checks" from the triage template; every finding, its fate, its
  tests and red lines; empty answers as "returned empty".
- Run log: counts per re-check, model, decisions, interruptions.
- Owner questions consolidated with the step's.
- Lessons into the area's doc (the next lens reads it).
- Acceptance item ticked with the counts.

## Retrofitting

A project without re-checks so far: run a **review re-play** of the last security review against
today's code first (it needs no plan), then add lenses to the next step that touches a protection.

## Verify

[`checklists/recheck-checklist.md`](checklists/recheck-checklist.md).
