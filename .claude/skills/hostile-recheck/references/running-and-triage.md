# Running a re-check and closing its findings

## 1. Inputs — the promise and the code, never the excuse

| Give | Never give |
|------|------------|
| the plan of the step (its decisions, risks, mine, the prompt itself) — **or** the review the step executes — **or** the inventory under refutation | stage notes, executor decisions, the run log |
| the code after the step (the repository at the close commit) | a summary of "what was done and why it is fine" |
| the schema (migrations) when the lens touches data | the previous re-check's answer (its fixes are in the code) |

Pick the promise by the kind of re-check:

- **Step lens** — the plan. It says what must hold; the code is checked against it.
- **Review re-play** — the review, *not* the plan. The plan is the author's interpretation of the
  review; a re-checker given the plan checks that interpretation.
- **Inventory refutation** — only the inventory and the code. The task is to prove the table wrong.

## 2. Who runs it

- **Same model tier as the orchestrator** (the most capable one in the run). The re-check is the
  last line before "done"; it is the worst place to save tokens.
- **A fresh context**: a new sub-agent, a new session, or a human who did not build it. Never the
  executor of the stages, never the orchestrator after it read the notes.
- **Parallel** when there are two disjoint lenses; each re-checker gets one.
- The re-checker **reads**. It does not edit files, does not run the build, does not commit. If the
  agent harness allows, give it a read-only tool set.

The plan's sub-agents table has the row in advance:

```markdown
| x.N | 2 × general: hostile re-checks A (<lens>), B (<lens>) | fresh context, parallel |
```

## 3. The answer

Only what reproduces, one entry per finding:

```
A3. server/transport/.../SettingsRouting.kt:42, domain/.../UpdateSettings.kt:31
    A member deactivated a minute ago still holds a valid access token with role Admin.
    PATCH /v1/tenant with reviewMode=Off → 200; the use-case checks the role from the command.
    The settings changed and no journal row was written (route not wrapped).
```

`file:line` (one or more) and three lines: the precondition, the call, the observable wrong result.
An optional rank (high/medium/low). **An empty answer is a valid result** and is recorded as
"returned empty" — it is information, not a failure of the re-check.

## 4. Triage — the orchestrator decides every finding

First **verify** it: open each `file:line`, trace the scenario through the code. A finding that does
not trace is "not reproduced" with one line why. Then give it one of four fates:

| Fate | When | What is recorded |
|------|------|------------------|
| **Fix** | reproduces and breaks the step's promise or an earlier one | the fix, the test (by id), its red line |
| **Owner question** | reproduces, but the fix needs a decision the plan did not close (a schema column the plan rejected, a product trade-off) | an owner-question id, the options, the cost of each |
| **Reject** | reproduces, but fixing it breaks a recorded rule (an ADR, a plan principle) | the rule by name and why it wins |
| **By design** | the behaviour is intended | a test that pins the observed behaviour, so the next re-check reads it as decided |

Examples from the evidence runs:

- *Reject*: "a question withheld by the egress gateway still pays for moderation" — skipping
  moderation would break the earlier principle that the gateway's refusal must not switch off the
  check for alarming text. Recorded with the principle's id; left to the owner as a cost question.
- *By design*: "pairing a device revokes the session that presented it" — intended (an adult's
  session must not live inside a shared device); a route test was added that pins the symptom (that
  session's refresh is `401`, the same adult's other session is `200`).
- *Owner question*: "an address enumeration moved to `GET /me` after an e-mail change" — closing it
  needs a "pending address" column the plan had rejected.

Write the triage into a scratch file (`recheck-findings.md`) as you go; it becomes the close note's
section. Template: [`../templates/triage-table.md`](../templates/triage-table.md).

## 5. Fixing — red first, in pairs, by id

The fixer (usually a fresh executor of the same tier, briefed with the triage table) for each
finding with fate *Fix*:

1. **Writes the test** for the scenario, named by the finding id: `"NN.N B3: …"`. Same layer the
   defect lives in — a route test for a missing wrapper, a real-database test for a column that
   survives, a fake-based use-case test for a missing check.
2. **Proves it red on today's code**: if the fix is not written yet, the test is red now; if it is,
   remove it temporarily (one or two lines, restored from a copy), run, record the failure message
   (`expected:<0> but was:<1>`, `List should be empty but has 1 elements …`), restore.
3. **Fixes the class**: asks "where else has this shape?" and fixes every place, or records the
   remainder as an owner question naming the places.
4. **Adds the pair** where a protection is concerned: `"NN.N B3 pair: …"` — the legitimate party is
   not refused; the neighbour's data is intact; the living tenant behaves as before.
5. **Checks collateral**: a fix that changes an answer (now an honest `403`) turns some old tests red
   for the right reason — their fixtures are fixed, never their assertions weakened; note each.
6. **Runs the gate** once after all fixes; build output to a file.

Re-checks often surface a **latent defect next to the finding** (a foreign key whose `ON DELETE SET
NULL` nulled the tenant id together with the target; an old test whose fixtures never reached the
branch). Fix it under the same finding with its own red line, and say so.

## 6. Recording

- **Close note**, section "Hostile re-checks": per finding — what, fate, test(s) with red line, fix,
  residue. Empty answers recorded as such.
- **Run log** (orchestrated runs): one line per re-check ("A: 4 groups, B: 8 places, model ×2"),
  one per decision not in the plan, the tier used, interruptions and resumes.
- **Owner questions** consolidated with the step's others.
- **Area references**: when a finding teaches a rule of an area (audit, erasure, uploads), the rule
  goes into that area's doc — the next step's lens is drawn from there.
- **Acceptance**: the plan's item "empty answer, or every finding closed or recorded" is ticked with
  the counts.

## 7. Waiver

Skipping the re-check on a step that needs one is allowed only as a written line in the close note:
who decided, why (no protection changed after all; a re-check of the same lens ran on the previous
step and the step touched nothing it covered), and what replaces it. The DoD treats a missing line
as not done.

## 8. What the evidence runs returned

| Run | Kind | Input | Returned | Fates |
|-----|------|-------|----------|-------|
| rollback flip | inventory refutation | inventory + code | 3 contested sites | 1 accepted (a new keep-writes site, red-proven), 1 rationale refuted but class kept → owner question, 1 kept (low confidence) |
| hardening | review re-play | review + code | 8 (4 scenarios, 4 minor) + 1 vacuous test | 4 fixed, 1 rejected (breaks an earlier principle), 3 owner questions; test fixtures corrected |
| tenant deletion | step lens | plan + code | 3 (high, medium, low) | 3 fixed + 1 latent FK defect; 1 earlier question closed "by design" with a pinning test |
| audit + personal scope | 2 step lenses, parallel | plan + code | A: 4 groups, B: 8 places (+1 from the scenario) | all 12 + 1 fixed red-first with pairs; adjacent and pre-existing residues to the owner |

Every one of these ran after a green gate with all the step's locks green.
