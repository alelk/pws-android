# Usage — Agent-orchestrated step

The plan is `stable` and written by [`doc-first-agentic-workflow`](../doc-first-agentic-workflow/SKILL.md):
stages as files, a mine with locks, a close stage. This is what the orchestrator does with it.

## 0. Decide whether to orchestrate

Orchestrate when the step has ~8+ stages or spans several layers (schema, domain, transport, client,
delivery) and the owner will not answer questions as they come. Otherwise run one executor per stage
and skip this skill.

## 1. Kickoff (before any launch)

1. Ask the owner the questions in [`templates/kickoff.md`](templates/kickoff.md). Minimum: scope,
   plan decisions accepted, sub-agents and tiers, commit authority, beyond-plan rule, stop points,
   what to do with checks the sandbox cannot run.
2. Create the run log `AUTONOMOUS-DECISIONS-step-NN.md` from the
   [DFW skeleton](../doc-first-agentic-workflow/templates/autonomous-decisions-log.md); first section =
   the answers, dated. Exclude it from git (`.git/info/exclude`) and check: `git check-ignore -v <log>`.
3. Note the base commit (`git rev-parse HEAD`) in the log: acceptance diffs and reverts start there.

## 2. Prepare the plan's "Sub-agents" section

1. Fill [`templates/ownership-map.md`](templates/ownership-map.md): per stage the sub-agents, the
   mode (parallel read / parallel own files / sequential / main agent / fresh context), the files or
   globs each owns, and the **shared files** list.
2. Mark the stages the orchestrator executes itself (the step's core boundary; SQL of migrations;
   a choice between options).
3. Write the briefs that must be given verbatim (inventory, mechanics, re-check) into the plan, from
   [`templates/briefs.md`](templates/briefs.md). The re-check prompts come from
   [`hostile-recheck`](../hostile-recheck/templates/recheck-prompts.md).
4. Save the per-stage ownership as a file the commit check reads, e.g. `build/owned-<stage>.txt`.

## 3. Run each stage — the loop

Details: [`references/the-stage-loop.md`](references/the-stage-loop.md).

1. **Close its decisions.** Read the stage file and the inventory; any open question that stage
   needs → decide (reversible) and log `O-NN.k-n`, or ask/stop (irreversible).
2. **Launch.** Brief = files + answer form + prohibitions. Parallel only for reads or disjoint
   owned writers that do not build. Record the tier.
3. **Verify the claims.**
   - `git status --porcelain` and the diff against the stage's ownership; shared files untouched.
   - Re-run the gate parts the stage touched **and the step's locks** yourself:
     `templates/gate.sh <stage> -- <gate command>`.
   - Read the notes: "Decisions", "Requests", "Open questions", "Red proofs".
4. **Triage** each executor decision: accepted / overturned (fix it now, within the stage) / owner
   question. Log ids.
5. **Apply shared-file requests** in one place, then the gate again.
6. **Commit** (if authorised): `templates/stage-commit-check.sh build/owned-<stage>.txt`, then the
   commit in the authorised form. Without authorisation: leave uncommitted, log "uncommitted".
7. **Log**: progress row (status, commits, tier), decisions, and the line `Next: NN.k+1 (<tier>)`.

## 4. When something breaks

| Event | Do | Reference |
|-------|----|-----------|
| sub-agent interrupted (limit, API error, sandbox restart) | inspect tree; resume with transcript or the resume brief; log it | [`interruptions-and-resume.md`](references/interruptions-and-resume.md) |
| gate red, not this stage's | fix minimal in its own commit, or stop; never carry it | [`the-stage-loop.md`](references/the-stage-loop.md) |
| gate killed (`137`) | constrained gate in parts; log the cause | [`templates/gate.sh`](templates/gate.sh) |
| a test fails sometimes | owner question with the test name; no silent retry loop | [`the-stage-loop.md`](references/the-stage-loop.md) |
| plan's "stop and ask" met, owner away | reversible → continue isolated with a `!!!` entry; irreversible → stop | [`run-log-and-owner.md`](references/run-log-and-owner.md) |
| owner says "pause" | finish the current sub-agent, log "Paused after X; next: Y (tier)" | [`interruptions-and-resume.md`](references/interruptions-and-resume.md) |
| your own context was compacted or the session restarted | rebuild state from the log, stage statuses and `git log <base>..` | [`interruptions-and-resume.md`](references/interruptions-and-resume.md) |

## 5. Close

1. Launch the re-checkers per [`hostile-recheck`](../hostile-recheck/SKILL.md): fresh context, senior
   tier, plan + code, **no notes, no log**.
2. Triage their findings in a scratch file; fixes by a senior sub-agent, each red-first; copy the
   triage into the close file.
3. Run the close stage ([DFW close](../doc-first-agentic-workflow/references/owner-questions-and-close.md)):
   scenario, acceptance numbers, "not run", consolidated questions.
4. End the log: "Step NN closed", the **priority list** (top five for the owner), the pointer to the
   close file's questions. Template in [`references/run-log-and-owner.md`](references/run-log-and-owner.md).

## 6. Verify

Walk [`checklists/orchestration-checklist.md`](checklists/orchestration-checklist.md).
