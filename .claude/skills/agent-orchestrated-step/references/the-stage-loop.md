# The stage loop

What the orchestrator does for every stage `NN.k`, in order. The plan's executor protocol (strict
order, no decisions beyond the plan, no drive-by fixes, green gate per stage) still binds every
sub-agent — see [DFW step plans](../../doc-first-agentic-workflow/references/step-plans.md).

## 1. Close the stage's decisions

- Re-read the stage file, its inventory sections and the open questions the previous stages left.
- Every question this stage needs answered is answered **now**: reversible → the orchestrator decides
  and logs `O-NN.k-n` with a one-line reason; irreversible → ask the owner or stop.
- Put the decisions into the brief ("decided: O-NN.0-3 — the archive reads without paging").

*Evidence:* "80.0 (inventory questions; decided by the orchestrator)" — six decisions logged before
the locks stage, among them a deviation from the plan's wording to be written into the ADR at close.

## 2. Launch

- Brief from [`templates/briefs.md`](../templates/briefs.md). Ownership from the plan's map.
- Note the tier and the start in the log only if the stage is long; the progress row is filled at 7.

## 3. Verify the claims

The sub-agent's answer is a claim. Check it against the tree:

1. `git status --porcelain` — every changed path inside the stage's ownership; shared files untouched
   (or exactly the requested change, if the orchestrator applied it).
2. Skim the diff for: deleted or weakened assertions, skipped/disabled tests, new `KNOWN_*`/allow-list
   entries without a reason, `TODO` left in production code, placeholders in docs.
3. Re-run the gate **yourself**: the modules the stage touched, every lock of the step, and — after a
   junior-tier stage — the full gate (constrained form if the sandbox needs it).
4. Read the notes' *Decisions*, *Requests*, *Open questions*, *Red proofs*. A lock without a red proof
   is not done.

## 4. Triage the executor's decisions

| Fate | Action | Log |
|------|--------|-----|
| accepted | nothing | "Accepted: executor decisions O-NN.k-A…D (one line)" — by id, not repeated |
| overturned | fix now, inside the stage (or a brief to a fixer) | `O-NN.k-n` with the reason |
| owner question | leave the code; open question in the stage notes | "Left to the owner: O-NN.k-n" |

An executor decision that contradicts an ADR or the plan text is never silently accepted: either the
code changes or the ADR/plan gets a correction at close, logged.

## 5. Shared-file requests

Apply all requests of the stage in one pass; regenerate pins (surface, vocabulary) with their own
tools, not by hand; gate again.

## 6. Commit (when authorised)

1. `templates/stage-commit-check.sh build/owned-NN.k.txt` — fails on leftovers (modified or untracked
   paths not staged) and on staged paths outside ownership not marked as orchestrator's.
2. Commit in the authorised form exactly (message style, author, trailer or none). Push only if the
   kickoff says so.
3. Two halves (server, client) → two commits; record both hashes in the progress row.

*Evidence:* a log mask in `deploy/` was left out of the 80.6 commit ("I committed without `deploy/`");
it was noticed only at the close stage and went into the 80.7 fix commit.

## 7. Log and move on

Progress row (status, commits, tier), decisions, interruptions, and `Next: NN.k+1 (<tier>)`.
Then the stage file's status and the step README's table row.

## Red gates

- **This stage's red** → the stage is not done; the sub-agent (or a fixer) continues.
- **A red that is not this stage's** → never continue on top of it. Find the commit that turned it
  red (`git bisect` or the last stages' commits), fix minimally in **its own commit** labelled as
  outside the stage, log it. If the fix is a decision, stop and ask.
  *Evidence:* the 81.3 executor reported "one red test, not of this stage: `AuditPortCallersTest`,
  red since commit 687a7309 (client 81.2)" — a lock's text scan matched new client class names; the
  orchestrator narrowed the scan to whole words (O-81.3-10). The red had already been committed.
- **Environment red** (memory kill `137`, a port taken, a container that did not start) → re-run once
  with the cause named in the log; if it repeats, the constrained gate in parts
  ([`kotlin-project-layout` constrained gate](../../kotlin-project-layout/references/constrained-gate.md)
  for Gradle). *Evidence:* step 67 — forced `--rerun-tasks` killed by memory twice; each part green
  separately after stopping the daemons.
- **Intermittent** (green on retry with no cause) → an owner question naming the test and the
  suspected cause (spec order, real clock, shared state). Never a retry loop until green.
  *Evidence:* O-81.8-8 "a gateway e2e test sometimes fails in the full gate — spec order".
- **Wall-clock dependent** (fails at certain hours) → fix the test's clock; log as drift outside the
  step. *Evidence:* step 67 notification test red during real quiet hours.

## Defects found outside the stage

The executor's rule is "record, do not fix". The orchestrator applies it too, with one exception:
a defect that makes the gate red is fixed (own commit). Everything else goes to the log as "possible
defect outside the step" with `file:line`, and to the close stage's questions.
*Evidence:* STEP-67-NOTES "POSSIBLE DEFECT OUTSIDE THE STEP: … check by hand"; "pre-existing defect,
not fixed".
