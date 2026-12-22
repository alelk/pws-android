# Briefs (verbatim, with slots)

Fill `<…>`. Keep the fixed sentences. Every brief ends with the forbidden list. Examples are
Kotlin/Gradle; substitute the project's gate and paths.

## 1. Count (inventory / classification) — junior, parallel, read-only

> Stage `<NN.0>`, inventory `<name>`. Read every file under `<paths or grep pattern>` where
> `<symbol or pattern>` occurs. For each occurrence decide `<the question>`.
> Answer only with a table of `<n>` columns: `file:line`; class `<A|B|C|?>`; `<column>`; a one-line
> quote. Use `?` when not sure — do not guess. At most 150 rows; if there are more, stop and say
> which sub-tree to split off.
> Do not edit anything, do not run the build, do not quote code beyond one line.

Example (rollback classification, step 76.0):

> Read each file in `domain/src/commonMain/**/{identity}` where `inRwTransaction(` occurs. For each
> call decide whether the block writes (`save`, `insert`, `update`, `append`, `delete`, a lock followed
> by a write) **before** a point where it can return `Left` (`raise`, `ensure`, `.bind()` on a result
> that can be `Left`). Answer: `file:line` of the call; class `R` (only reads before the refusal),
> `A` (writes, and a refusal after the write must roll it back), `K` (writes, and the write must
> survive the refusal) or `?`; `file:line` of the first
> write; `file:line` of the refusal after it; a quote of a comment saying the write must stay. Give
> `K` only with an explicit comment or when the write is an attempt counter, a limit reservation or
> a journal.

The orchestrator does not start the stage that depends on the table while any `?` remains (step 76:
"the flip does not begin while the table has a `?`").

## 2. Mechanics (follow a contract change) — middle, sequential

> The contract has already changed: `<what exactly: renamed X to Y, new required field Z>`.
> Run `<./gradlew :api:client:compileKotlinJvm :features:compileKotlinJvm> > build/<NN.k>-mech.log 2>&1`
> and read only the error lines (`grep -E '^e: ' build/<NN.k>-mech.log`).
> Fix the errors with the minimal change. Behaviour stays the same; add no functions; touch only
> files under `<owned globs>`. If an error needs a decision (what to show, what to call it) — do not
> decide, return it.
> Answer: the list of changed files with the number of edits; the unresolved errors with `file:line`
> and the decision each needs.
> Forbidden: files outside `<owned globs>`, shared files (`<list>`), commits, weakening a test.

## 3. Owned writer (a stage half) — tier by the work

> Execute stage `<NN.k>` (`<path to stage file>`), part `<server | client | …>`.
> Read: the stage file; `<inventory.md §n>`; `<exact paths>`. Closed decisions you must follow:
> `<L4, L7; O-NN.0-3: one line each>`. Do not read the main plan.
> You own: `<globs>`. Shared files (`<list>`) are not yours: if you need a change, write
> `Request (shared): <file> — <change> — because <reason>` in your notes.
> Each lock this stage turns on: prove it red on a deliberately broken implementation, restore,
> record the failure line. Each protection: two tests (the stranger refused, the rightful one not).
> Gate: `<gate command> > build/<NN.k>.log 2>&1`; read the failure lines and the tail only.
> Write your notes in the stage file, section "Executor notes": Done (module → files), Build (command,
> result, anything red and whose), Red proofs, Decisions (number them `O-<NN.k>-A, B, …`), Requests
> (shared), Open questions. `<If a consumer follows: write the section "For the next stage".>`
> A fork the plan did not decide: do not decide; describe it under Open questions and take the
> narrowest reversible path that keeps the build green, saying so.
> Forbidden: files outside your globs, shared files, commits, push, fixes outside the stage, deleting
> or weakening tests, new entries in allow-lists (`KNOWN_*`) without a reason in the same line.
> `file:line` references are hints; locate by symbol.

## 4. Consumer (after a producer) — junior/middle, sequential

> Execute the `<client>` part of stage `<NN.k>`. Your input is the section "For the next stage" in
> `<path to stage file>` — the server is done and committed; do not change it.
> Read also: `<screens doc / words list / design frames>`, and the existing pattern in `<path>`.
> You own: `<client globs>`, `<i18n file>` keys prefixed `<prefix_>` only.
> `<Same notes, gate, forbidden list as brief 3.>`
> If the handoff is missing something you need (a field, an error reason, a route), do not invent it
> and do not change the server: list it under "Handoff gaps".

## 5. Resume (after an interruption, when the transcript cannot be continued)

> You are continuing stage `<NN.k>` (`<part>`) after an interruption (`<cause>`). The original brief
> follows unchanged below. Already changed (from `git status`): `<list>`. Notes so far: `<stage file
> section>`. Continue from there: do not redo what the diff shows; a half-edited file is finished,
> not rewritten; re-run the gate before you report.
> `<original brief>`

## Re-checker

Not here: use [`hostile-recheck/templates/recheck-prompts.md`](../../hostile-recheck/templates/recheck-prompts.md)
verbatim. Its input list names what **not** to read: stage notes, the run log, commit messages.
