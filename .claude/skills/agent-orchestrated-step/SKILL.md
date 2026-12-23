---
name: agent-orchestrated-step
description: Use when one AI agent (Claude Code, Codex, Junie, Cursor) runs a large multi-stage step of a written plan unattended as an orchestrator launching sub-agents, any stack. Covers the kickoff with the owner (scope, commit authority, beyond-plan rule, stop points, what the sandbox cannot run), the ownership map (one writer per file; shared files such as migrations, API/route pins, error-code lists, i18n and DI registries held by the orchestrator through requests), briefs as a file list plus a fixed answer form, sub-agent kinds (count, mechanics by compiler errors, owned writer, producer-to-consumer handoff in the stage file, fresh-context re-checker), model tiers by work, the per-stage loop (decide first, launch, verify claims, re-run the gate itself, triage executor decisions, apply requests, commit from git status), build output in a log, inherited red gates, flaky tests, interruptions and resume, stop conditions while the owner is away, and a run log ending in a priority list.
metadata:
  version: "1.0.0"
  requires: "doc-first-agentic-workflow"
  project-types: "any-project-built-with-ai-agents"
---

# Agent-orchestrated step

## When to use

A step plan is `stable`, it has eight or more stages across several layers, and the owner says
"build the whole plan, I'll check later". One agent — the **orchestrator** — runs the stages in order
and hands parts of the work to **sub-agents**. The plan-side rules (stages, executor protocol, the
mine, the close stage, the decisions log skeleton) live in
[`doc-first-agentic-workflow`](../doc-first-agentic-workflow/SKILL.md) and its
[`orchestrated-execution.md`](../doc-first-agentic-workflow/references/orchestrated-execution.md).
This skill is the **orchestrator's operating manual**: what to do before the first launch, inside
each stage, when something breaks, and at the end of the run.

Not for: a step of under ~8 files or a single layer (one executor, no sub-agents), an interactive
session where the owner answers every question as it comes.

## The mine

**The run reports every stage done while the tree holds a change nobody verified or decided.** It
has three faces, each seen in the evidence project:

| Face | How it happens | Lock |
|------|----------------|------|
| **Lost or stray write** | two writers in one file; the orchestrator commits by a path list and leaves a file out; a sub-agent edits a shared file | ownership map + [`templates/stage-commit-check.sh`](templates/stage-commit-check.sh) |
| **Unverified green** | a sub-agent says "build green" after running only its module; the next stage inherits a red lock and works around it | the orchestrator re-runs the gate itself before every commit; a red not of this stage blocks |
| **Invisible decision** | a sub-agent picks an option the plan left open; nobody can find it after the run | brief: "a fork is returned, never decided"; every decision gets an id in the run log the turn it is taken |

## Model

```
kickoff (owner answers, recorded)  →  ownership map + briefs in the plan's "Sub-agents" table
   │
   ├─ per stage k ─────────────────────────────────────────────────────────────────────────┐
   │   1 close the decisions stage k needs (inventory questions → orchestrator decides, logs) │
   │   2 launch: count (parallel, read) │ owned writers (parallel, disjoint, no build)        │
   │             │ one builder at a time │ producer → consumer via the stage file             │
   │   3 verify claims: diff vs ownership, re-run the gate, read the notes' decisions         │
   │   4 triage executor decisions: accept │ overturn │ owner question  → log ids            │
   │   5 apply shared-file requests (orchestrator only) → gate → commit from git status      │
   │   6 log: progress row (commits, tier), decisions, "next: k+1 (tier)"                     │
   └──────────────────────────────────────────────────────────────────────────────────────────┘
   │
close stage: re-checkers (fresh context, no notes) → fixes red-first → acceptance → "not run"
   │
end of run: log ends with a priority list for the owner and a pointer to the close file
```

## Hard rules

- ❌ **No launch before the kickoff is recorded.** Scope, plan decisions accepted or excepted, sub-agents
  and tiers, **commit authority** (none / per stage; message form; author; trailer; push or not), the
  beyond-plan rule, stop points, what to do with checks the sandbox cannot run. *Mine:* an unattended
  run that commits in the wrong name, pushes, or stops at the first question.
  → [`templates/kickoff.md`](templates/kickoff.md)
- ❌ **One writer per file, per stage, decided before launch.** The plan's ownership map names the
  files (or globs) each sub-agent owns and the **shared files** nobody but the orchestrator touches:
  baseline migrations, route/API-surface pins, wire-vocabulary or error-code lists, i18n string
  tables, DI/registry modules, lockfiles, the changelog. A sub-agent that needs a shared file writes a
  **request** in its notes. *Mine:* the later writer silently drops the earlier one's change.
  → [`references/ownership-and-parallelism.md`](references/ownership-and-parallelism.md)
- ❌ **Never two builders at once.** Parallel sub-agents only read, or write disjoint files without
  building; one build tool daemon, one test database, one port range. The merged build is the
  orchestrator's. *Evidence:* two parallel Gradle builds killed by memory in the sandbox (step 78.6) —
  stages ran strictly in sequence after that.
- ❌ **A stage is never launched with an open decision in it.** Questions the inventory stage raised
  are decided by the orchestrator (reversible) or asked (irreversible) **before** the stage that needs
  them, and logged with ids. The brief says: "a fork you meet is returned in your answer, not decided".
  *Evidence:* "inventory questions; decided by the orchestrator" O-80.0-1…6, O-81.0-1…10.
- ❌ **A sub-agent's "green" is a claim, not a fact.** Before committing a stage the orchestrator
  re-runs, itself, the gate parts the stage touched **and every lock of the step**. *Evidence:* a
  client stage (junior tier, client tests only) was committed with a server-side lock red
  (`AuditPortCallersTest` red since the 81.2 client commit); the next stage found it and recorded "one
  red test, not this stage's".
- ❌ **A red gate is never carried into the next stage.** A red that is not this stage's is fixed
  first (minimal, its own commit, logged as "outside the stage") or the run stops. Never "known red,
  continue". *Evidence:* a test red only in real-clock quiet hours fixed in a separate commit and
  flagged as drift (step 67).
- ❌ **Commit from `git status`, never from a list of directories.** Every changed path is either in
  the commit or named as deliberately left. *Evidence:* a log mask under `deploy/` missed the 80.6
  commit because the orchestrator committed "without `deploy/`"; noticed only at the close stage.
  → [`templates/stage-commit-check.sh`](templates/stage-commit-check.sh)
- ❌ **Build output never enters a context.** `<gate> > build/<stage>.log 2>&1`, then the failure
  lines and a short tail. A retry that went green is logged with its cause (memory kill `137`, a port);
  a test that fails intermittently becomes an owner question, not a retry loop.
  → [`templates/gate.sh`](templates/gate.sh)
- ❌ **Interrupted means resumed, not restarted.** A sub-agent killed by a usage limit, an API error or
  a sandbox restart is continued with its own transcript where the tool allows it, otherwise
  re-briefed with `git status`, the diff so far and its notes so far. The log says "interrupted by X
  and resumed". *Mine:* a restart that re-does half-written files a different way.
  → [`references/interruptions-and-resume.md`](references/interruptions-and-resume.md)
- ✅ **The brief is a list of files and an answer form**, not "read the plan": the stage file, exact
  paths or grep patterns, what to return (a table; files changed; decisions taken; requests for shared
  files; open questions), and what is forbidden (other files, shared files, commits, decisions).
  `file:line` in a brief is a hint — locate by symbol. → [`templates/briefs.md`](templates/briefs.md)
- ✅ **Sequential sub-agents hand over through the stage file, not through the orchestrator's
  retelling.** The producer (server) writes a "For the next stage" section (routes, bodies, error
  reasons, what is not done); the consumer's (client) brief is that section.
  → [`templates/stage-handoff.md`](templates/stage-handoff.md)
- ✅ **Model tier by the work, recorded per stage.** Inventory, docs, screens by an existing pattern →
  junior; mechanics by compiler errors → middle; domain, schema, erasure, audit, security, the mine's
  locks, fixes of re-check findings → senior; re-check → senior in a fresh context. The progress row
  names the tier actually used. → [`references/briefs-and-tiers.md`](references/briefs-and-tiers.md)
- ✅ **Every decision has an id in the run log the turn it is taken**: the orchestrator's
  `O-NN.k-n`; the executor's from its notes, triaged as *accepted* (listed by id), *overturned*
  (with the reason), or *left to the owner*. Log skeleton:
  [`doc-first-agentic-workflow/templates/autonomous-decisions-log.md`](../doc-first-agentic-workflow/templates/autonomous-decisions-log.md);
  what to add and when → [`references/run-log-and-owner.md`](references/run-log-and-owner.md).
- ✅ **A "stop and ask" condition met while the owner is away**: reversible (a revert of one commit
  undoes it) → continue *isolated*: own commit, a `!!!` entry in the log with the number and the
  revert recipe; irreversible (data, a published contract, money) → stop. *Evidence:* a bundle-size
  ceiling crossed in step 67 — stages continued, each overrun commit revertible, the decision left to
  the owner at the top of the priority list.
- ✅ **Re-checkers get the plan and the code, never the notes or the log**
  → [`hostile-recheck`](../hostile-recheck/SKILL.md). Their findings are triaged in a scratch file and
  copied into the close stage.
- ✅ **The run ends with a priority list**: the five things the owner must look at first (crossed
  ceilings, residual defects, decisions against the plan, "not run"), then a pointer to the close
  file's consolidated questions.

## Templates

| File | What |
|------|------|
| [`templates/kickoff.md`](templates/kickoff.md) | questions to the owner before an unattended run; the recorded answer line; log exclusion |
| [`templates/ownership-map.md`](templates/ownership-map.md) | the plan's sub-agents table with modes, owned files, shared files, request format |
| [`templates/briefs.md`](templates/briefs.md) | five briefs verbatim with slots: count, mechanics, owned writer, consumer, resume |
| [`templates/stage-handoff.md`](templates/stage-handoff.md) | the producer's "For the next stage" section |
| [`templates/gate.sh`](templates/gate.sh) | run the gate into a log, print failures and a tail, name a memory kill |
| [`templates/stage-commit-check.sh`](templates/stage-commit-check.sh) | before a stage commit: leftovers and writes outside the stage's ownership fail |

## References (load on demand)

- [`references/ownership-and-parallelism.md`](references/ownership-and-parallelism.md) — the map, shared files and requests, when parallel, when no sub-agent, merging stages.
- [`references/briefs-and-tiers.md`](references/briefs-and-tiers.md) — anatomy of a brief, the five kinds, answer forms, tiers, what a sub-agent must never be asked.
- [`references/the-stage-loop.md`](references/the-stage-loop.md) — the orchestrator's loop per stage, verifying claims, red gates, flaky tests, out-of-stage defects, commits.
- [`references/interruptions-and-resume.md`](references/interruptions-and-resume.md) — sub-agent interruptions, the orchestrator's own context loss, owner pauses, stop points.
- [`references/run-log-and-owner.md`](references/run-log-and-owner.md) — kickoff, decision ids and triage, `!!!` entries, the end-of-run priority list.

## Variants / open decisions

- **Per-stage commits vs one commit at the end.** Per-stage needs explicit pre-authorisation; it buys
  revertible stages and bisectable history. Without it the tree stays uncommitted and the log says so.
- **Server and client of one stage as two commits** (senior + junior tier) or one. The evidence
  project used two; merging two client halves of different stages into one run saved context.
- **The orchestrator executes a stage itself** when the stage is the step's core boundary (a privacy
  boundary, an erasure function, a queue rule) — the plan's table says "main agent".
- **Worktrees per parallel writer** (`git worktree`, Claude Code isolated worktrees) remove file
  collisions but not the shared build/database; merge order is still the orchestrator's.
- **Log location**: repo root + `.git/info/exclude` (evidence) vs a scratch directory outside the
  repo; the former survives a session, the latter a `git clean -x`.

## Related

- [`doc-first-agentic-workflow`](../doc-first-agentic-workflow/SKILL.md) — plans, stages, executor protocol, close stage, the log skeleton, commit default.
- [`the-mine-and-locks`](../the-mine-and-locks/SKILL.md) — the locks stage the orchestrator re-runs before every commit.
- [`hostile-recheck`](../hostile-recheck/SKILL.md) — the fresh-context re-checkers at close.
- [`kotlin-project-layout` → constrained gate](../kotlin-project-layout/references/constrained-gate.md) — the split gate in a memory-poor sandbox (Gradle).
- [`pre-deploy-schema-policy`](../pre-deploy-schema-policy/SKILL.md) — why baseline migrations are shared files with one writer.

## Apply this skill

Step-by-step → [`USAGE.md`](USAGE.md). Verify → [`checklists/orchestration-checklist.md`](checklists/orchestration-checklist.md).

## Evidence

family-planner: `AUTONOMOUS-DECISIONS-step-78..81.md` (kickoff answers, progress with tiers, decisions
O-NN.k-n, interruptions resumed in 79.5, 79.8, 81.1, 81.3, 81.6, 81.9, owner pauses in 79 and 80),
`STEP-67-NOTES.md` (one sub-agent per stage, out-of-stage fix as its own commit, a ceiling crossed with
the owner away, the closing priority list), `plans/step-76-before-the-first-row.md` "Sub-agents" (rules
1–7, verbatim briefs), the "Sub-agents" table and ownership split of `plans/step-81-*.md`,
`plans/step-81/81.3-consent.md` (inherited red lock, "For the client" handoff), `plans/step-80/README.md`
(sandbox gate).
