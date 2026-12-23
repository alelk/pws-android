# Kickoff — before an unattended orchestrated run

Ask the owner these, in one message, before the first launch. Record the answers dated in the run
log's first section ("Your decisions"). An unanswered item takes the **default** in brackets, and the
log says so.

## Questions

1. **Scope.** The whole plan end to end, or up to stage `NN.k` / the plan's stop point? [up to the
   plan's first stop point]
2. **Plan decisions.** Are decisions `L1–Ln` (and the open questions answered in the plan) accepted as
   written? Exceptions? [as written]
3. **Sub-agents.** Allowed? Model chosen by the orchestrator per the tier table, or fixed? [allowed,
   per tier table]
4. **Commits.** None / one per stage (server and client halves separately) / one at the end.
   Message style (e.g. Conventional Commits, one line). Author (your name / the agent's). Trailer
   (none / co-author line). Push and PR: no / yes, to which remote. [no commits]
5. **Decisions beyond the plan.** "Reversible ones at your discretion, logged; irreversible ones —
   stop and ask" — or stricter? [reversible at discretion, logged]
6. **Stop conditions while you are away** (ceilings, budgets, "stop and ask" lines in the plan):
   continue isolated when reversible, or stop? [continue isolated when reversible]
7. **What the sandbox cannot do** (stand rehearsal, real provider keys, browser walk, size measure):
   "do what is possible, the rest is *not run*"? [yes]
8. **Reachability.** Will you answer during the run (and how), or is it fully unattended? [unattended]

## Recorded line (example)

```markdown
## Your decisions (owner's answers)

- 2026-10-15: implement the whole plan end to end; sub-agents with the model chosen per task;
  commits between stages, Conventional Commits, one line, in your name, no agent trailer; no push.
  Decisions L1–L26 accepted as in the plan. Beyond-plan: reversible at my discretion, logged here.
  Manual acceptance: what the sandbox allows; the rest "not run".
- Base commit: 3f9c2a1e.
```

## Setting up the log

```bash
STEP=81
LOG="AUTONOMOUS-DECISIONS-step-${STEP}.md"
grep -qxF "$LOG" .git/info/exclude || echo "$LOG" >> .git/info/exclude
cp "<skills>/doc-first-agentic-workflow/templates/autonomous-decisions-log.md" "$LOG"   # then fill
git check-ignore -v "$LOG"        # must print the .git/info/exclude rule
git rev-parse HEAD                # base commit → the log
```

In a git worktree, `.git` is a file: use `$(git rev-parse --git-common-dir)/info/exclude`.

## Commit authority — how it binds

- The authorisation is the log's first line; commits follow it **exactly** (author, trailer or none,
  push or none). A tool default that adds a trailer or pushes is overridden by the recorded answer.
- No authorisation → the tree stays uncommitted at the end, and the last log line says
  "uncommitted; N files changed since <base>".
