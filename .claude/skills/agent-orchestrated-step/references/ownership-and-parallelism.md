# Ownership and parallelism

## The one rule

**The orchestrator decides and holds the shared state; a sub-agent either counts (reads and returns a
table) or carries mechanics (writes the files it owns).** Every other use of a sub-agent spends tokens
re-telling context and invites it to re-decide what the plan closed.

## The ownership map

Written in the plan's "Sub-agents" section before stage x.1 ([`templates/ownership-map.md`](../templates/ownership-map.md)).
For every stage that launches a writer:

- **Owned** — files or globs this sub-agent may create or change. Prefer directories by bounded
  context or layer (`transport/audit/**`, `identity/consent/**`, `client/screens/settings/**`).
- **Read-only** — what it needs to read (the stage file, the inventory, contracts it consumes).
- **Shared** — the step-wide list nobody but the orchestrator writes.

### Shared files (typical)

| Kind | Examples | Why one writer |
|------|----------|----------------|
| Schema | baseline migrations, schema dumps "before" | two edits in one migration merge into SQL that never ran |
| Surface pins | route/API surface file, OpenAPI, wire-vocabulary list | each writer regenerates the whole file from its own tree |
| Closed lists | error codes, validation reasons, audit kinds, feature flags | duplicates or gaps in an append-only list |
| Registries | DI modules, route registration, navigation graph, plugin lists | last writer wins on the same lines |
| Shared DTO files | one file per context of request/response types | concurrent edits of adjacent declarations |
| i18n tables | string resources per locale | locale parity breaks |
| Build/lock files | version catalogue, lockfiles, changelog | resolution order differs per writer |

A sub-agent that needs a shared file writes a **request** in its notes:

```
Request (shared): <file> — <exact change> — because <one line>.
e.g. Request (shared): db/V001__baseline.sql — add 'consent_changed' to DOMAIN audit_kind — new kind of stage NN.3.
```

The orchestrator applies all requests of a stage in one pass, then runs the gate. *Evidence:* in step
81, `V001`, `V008`, `api-surface.txt`, `wire-vocabulary.txt`, `ApiErrorCodes`, `IdentityDtos.kt` were
the orchestrator's only, "by requests from the sub-agents' notes".

## When parallel

| Mode | Allowed when | Build? |
|------|--------------|--------|
| parallel, read | always (inventories, classification) | no |
| parallel, own files | ownership disjoint **and** no sub-agent builds or runs tests | no — orchestrator builds after merge |
| sequential | one builds, or the second consumes the first's output | one at a time |
| main agent | the stage is a choice, a boundary, or migration SQL | orchestrator |
| fresh context | re-checks | no (they read) |

Why no parallel builders: the build daemon, the test database, the container ports and memory are
shared. *Evidence:* two parallel Gradle builds in an 8 GB sandbox were killed by memory (step 78.6);
the rule became "stages strictly in sequence".

Several *stages* may run in parallel only when the plan says so and names each stage's owned files
(step 81: 81.2, 81.3, 81.6, 81.8 "may run in parallel if the orchestrator splits them by files"). In
practice the evidence runs stayed sequential — the build is the bottleneck, not the writing.

## When no sub-agent

- the change is under ~8 files;
- it is SQL of the migrations (the schema is the orchestrator's);
- it is a choice between options, or a boundary the whole step rests on;
- the next step depends on understanding, not on a result.

*Evidence:* step 76 — "up to twelve launches per step; six of them cheap parallel reads at 76.0 that
spare the main agent reading 78 domain files"; stages 81.4 and 81.7 "no — main agent (the boundary and
its function; ADR and the queue)".

## Merging and splitting work

- **Server then client** of one stage as two sub-agents (senior, then junior) with two commits is the
  default split; the handoff is the stage file's "For the next stage" section.
- **Two client halves of different stages** may run in one sub-agent when both server halves are done
  and committed; log it ("client 81.6 merged with client 81.8 to save context").
- Never merge a senior-tier stage into a junior-tier run to save a launch.

## Worktrees

Isolated worktrees per writer (`git worktree add`, or the agent tool's isolation option) prevent two
writers in one file but share nothing else safely: database, ports and the merge are still the
orchestrator's. Merge in the plan's stage order, gate after each merge.
