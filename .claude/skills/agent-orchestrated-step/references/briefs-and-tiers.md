# Briefs, answer forms and model tiers

## Anatomy of a brief

A brief is the sub-agent's whole world. Five parts, in this order:

1. **Task in one sentence** with the stage id ("Stage NN.3 server half: …").
2. **Read** — the stage file, the inventory sections it needs, exact paths or grep patterns. Never
   "read the plan": the whole plan costs a sub-agent 15–20 k tokens and invites it to re-decide closed
   decisions. If a closed decision matters, quote it.
3. **Owned files** — what it may write; **shared files** it may not (requests instead).
4. **Answer form** — a fixed shape (below). Prose and quoted code are not accepted.
5. **Forbidden** — other files, shared files, commits, push, decisions the plan did not make, drive-by
   fixes, weakening a test. "A fork you meet goes into your answer as an open question."

`file:line` references are **hints**: lines drift between the plan and the code. "Locate by the
function's name; a difference in meaning goes into your notes." *Evidence:* step 67 inventory found
plan line numbers shifted (`SkipSlot.kt:146-152`, not `148-151`); step 74 protocol item 2.

## The five kinds

| Kind | Writes | Builds | Returns | Tier |
|------|--------|--------|---------|------|
| **Count** (inventory, classification) | nothing | no | table `file:line · class · one-line quote`, ≤150 rows | junior; middle if light judgement |
| **Mechanics** (follow a contract change through compiler errors) | owned files | its module only | files changed; errors that need a decision, unresolved | middle |
| **Owned writer** (a stage half) | owned files + its stage notes | its modules + locks it touches | notes: what changed, red proofs, decisions, requests, open questions | by the work (below) |
| **Consumer** (client after server) | owned files + notes | its modules | as owned writer; plus "handoff gaps" | junior / middle |
| **Re-checker** | nothing | no | `file:line` + three-line scenario per finding, or empty | senior, fresh context |

Templates: [`templates/briefs.md`](../templates/briefs.md); the re-checker's prompt lives in
[`hostile-recheck`](../../hostile-recheck/templates/recheck-prompts.md).

### Answer-form rules

- **Count** answers over ~150 rows mean the brief was too wide — split by context, do not raise the limit.
- A count answer uses a closed set of classes plus `?` for "not sure"; the orchestrator resolves `?`.
- **Mechanics**: "fix compiler errors with the minimal change; behaviour unchanged; no new functions;
  if an error needs a decision (what to show, what to name) — do not decide, return it". Read only the
  error lines of the build log (`e: ` / `error:`).
- **Owned writer** notes are in the stage file, section "Executor notes", with fixed subsections:
  *Done* (table module → files), *Build* (command, result, anything red and whose), *Red proofs*
  (which temporary break made which lock fail, with the failure line), *Decisions* (lettered or
  numbered `O-NN.k-n`), *Requests (shared)*, *Open questions*.

## What a sub-agent is never asked

- to choose between options the plan left open;
- to edit a shared file;
- to commit, push, open a PR, or change git configuration;
- to "review" work using the executor's notes (that is a confirmation, not a review);
- to judge whether the whole step is done.

## Model tiers

| Work | Tier | Evidence (runs 78–81) |
|------|------|-----------------------|
| inventory, grep classification, docs edits, close-stage paperwork | junior | x.0 and close stages on the junior model |
| client screens by an existing pattern, i18n, gallery frames | junior | "opus + sonnet (client)" rows |
| mechanics by compiler errors, classification with light judgement | middle | step 76 briefs |
| domain, schema, erasure, audit, authority, budgets, the mine's locks | senior | locks stages "opus ×2" |
| fixes of re-check findings | senior | "opus (fixes)" at 81.9 |
| hostile re-check | senior, same as orchestrator, fresh context | "opus ×2 (re-checks)" |

Record the tier actually used in the progress row. A junior-tier stage is the first suspect when
something is wrong later — and the orchestrator re-runs the **whole** gate after it, not just the
client's tests. *Evidence:* the 81.2 client commit (junior tier) turned a server lock red; nobody ran
it until the next stage.

Tier names are relative: "senior" = the orchestrator's own model or the strongest available;
"junior" = the fastest that follows a pattern reliably.
