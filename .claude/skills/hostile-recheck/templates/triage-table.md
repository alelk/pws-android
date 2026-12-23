# Template — re-check triage table and close-note section

## Scratch triage (orchestrator, `recheck-findings.md` in the scratchpad)

```markdown
# Step NN — hostile re-check findings

Base commit: <sha>. Re-checks: A (<lens>, <model>), B (<lens>, <model>). Answers verbatim below the table.

| Id  | Where                  | Scenario (short)                                     | Traced? | Fate           | Decision / reason                           | Test(s)                                   |
|-----|------------------------|------------------------------------------------------|---------|----------------|---------------------------------------------|-------------------------------------------|
| A1  | `…/ClaimWork.kt:57`    | consent withdrawn after queueing → words still sent  | yes     | fix            | the claim is the last door; re-reads it     | `ClarificationTest` "NN.N A1", pair       |
| A2  | `…/DeviceRouting.kt:30`| refused device exchange leaves no row                | yes     | fix            | new kind; success `skip` (noise)            | `DeviceSessionRoutesTest` "NN.N A2"       |
| A3  | `…/Settings.kt:31`     | role from the token on settings                      | yes     | fix (class)    | same check on decide + settings; rest: none | two domain tests + one route test         |
| B4  | `…/Settle.kt:88`       | settle after erasure writes trace + words            | yes     | fix            | erased → no trace row, to a human           | `…UseCasesTest` "NN.N B4", pair           |
| B9  | `…/Thread.kt:12`       | model's questions in an erased thread stay           | yes     | owner question | = O-NN.4-3                                  | —                                         |
| A5  | `…/Gateway.kt:40`      | withheld question still pays for moderation          | yes     | reject         | breaks P20 (withheld text is still checked) | —                                         |
| B10 | `…/Pair.kt:66`         | pairing revokes the presenting session               | yes     | by design      | ADR 00xx                                    | route test pins the symptom               |
| B11 | `…/X.kt:5`             | …                                                    | **no**  | not reproduced | <one line why>                              | —                                         |
```

## Close-note section (copied from the scratch triage after the fixes)

```markdown
### N. Hostile re-checks

Re-checks A (<lens>) and B (<lens>) ran as sub-agents of the orchestrator on the plan's prompts
(fresh context, <model>); the orchestrator's decisions were carried out by <executor, model>, <date>.
Rule: a test per finding, proven red on today's code (the fix removed by one or two lines, test red,
fix restored), then the fix; for protections, the pair "refused / not refused". Base: `<sha>`.
<Schema edited in place → reset-data deploy, if so.>

**A1. <One-line defect.>** Done: <fix, the class covered>. Tests: `<Class>` "NN.N A1: …" — **red**
without the fix (`<failure message>`); pair "…" green.

**B4. …**

**Not fixed by decision:** <id> — <reason / owner question id>.

**Gate after the re-checks:** `<command>` — <result> (`build/gate.log`; test counts). <Flaky tests seen
and re-run, with their known cause.>
```

## Run-log lines (orchestrated runs)

```markdown
### NN.N hostile re-checks (<model> × 2)
- A: <n> findings (<one line each>). B: <n> (<one line each>).
- Decisions: scratch `recheck-findings.md` (copied into NN.N). Not fixed (owner): <ids>.

### NN.N fixes (<model>; interrupted by <limit> and resumed, if so)
- All <n> closed by red-proven tests. Accepted executor decisions: <ids>. Open to the owner: <ids>.
```
