# The run log and the owner

The log's skeleton (owner's answers, progress, decisions taken without you) is
[`doc-first-agentic-workflow/templates/autonomous-decisions-log.md`](../../doc-first-agentic-workflow/templates/autonomous-decisions-log.md).
This file says **when** to write what, and the sections an orchestrated run adds.

## Where it lives

`AUTONOMOUS-DECISIONS-step-NN.md` at the repository root, excluded through `.git/info/exclude` (never
committed, never pushed, not lost on branch switches). Check after creating:
`git check-ignore -v AUTONOMOUS-DECISIONS-step-NN.md` prints the exclude rule. One file per step; the
owner reads it first after the run; stage notes stay the detail.

## The kickoff section

The owner's answers, dated, in substance verbatim ([`templates/kickoff.md`](../templates/kickoff.md)).
Examples of the recorded line:

> 2026-10-15: implement the whole plan end to end; sub-agents with the model chosen per task; commits
> between stages, Conventional Commits, one line, in your name, no agent trailer; no push. Decisions
> L1–L26 accepted as in the plan.

> Manual acceptance: do what the sandbox allows, the rest is "not run" in the open questions.
> From 2026-10-06: decisions beyond the plan I take myself and record here.

Add the **base commit** (`git rev-parse HEAD` at kickoff).

## Progress

`| Stage | Status | Commits | Tier |`, a row per stage written when the stage ends. Two halves →
both hashes and both tiers ("senior + junior (client)"). Interruptions in the stage's decision
heading: "### NN.3 (server, senior; interrupted by a limit and resumed)". Close with
"**Step NN closed.**" and the one-line result.

## Decisions taken without you

Per stage, a heading with what and who decided. Entry forms:

- `**O-NN.k-n.** <decision> — <reason>.` — the orchestrator's own.
- `Accepted: executor decisions O-NN.k-A…D (<one line>).` — triaged, listed by id.
- `Left to the owner: O-NN.k-n (<one line>).`
- `**Important for the product:** …` — a decision that follows from the plan but changes what users
  see; it gets bold so the owner does not miss it in a list of forty.

Write the entry **the turn the decision is taken**. A decision reconstructed at the end of a run is a
decision whose reason is lost.

### `!!!` entries

Reserved for: a ceiling or budget crossed, a confirmed deadlock or data race, a pre-existing defect
that can block users, a decision against an ADR. Each has the number or the scenario, what was done,
and how to undo it. They go to the top of the priority list.

## Sections an orchestrated run adds

```markdown
## Pauses
- YYYY-MM-DD: paused at your request after NN.k. Next: NN.k+1 (<tier>).
- Continued at your command: <scope>.

## Outside the step
- Fixed (own commit <hash>): <test/defect> — <cause>. Drift outside the step — have a look.
- Possible defect, not fixed: <file:line> — <one line>. Check by hand.

## Re-checks
- A (<lens>): <n findings, one line each>. B: …
- Triage: scratch file `recheck-findings.md` → copied into NN.N-close.md §<n>.

## For you first
1. <!!! item: number, limit, undo recipe>
2. <residual defect>
3. <decision against the plan / an ADR>
4. <confirmation needed>
5. <not run: what and why>
Full list of open questions: plans/step-NN/NN.N-close.md §<n>.
```

*Evidence:* STEP-67-NOTES ends with "Priority for you: (1) web ceiling +46 202 B; (2) residual deadlock
on reopen (one of two requests gets 500); (3) …; (5) manual acceptance (browser, real user)".

## The owner reads it after the run

Order the owner will read in: "For you first" → `!!!` entries → "Important for the product" → the
rest by stage. Keep entries one line; details are in the stage notes the entry names.

## Question ids

`O1…On` belong to the plan; `O-NN.k-n` to stage `NN.k` (numbered, the orchestrator's or the
executor's), `O-NN.k-A…` to an executor's lettered decisions inside a stage. The close stage
consolidates open ones ([DFW owner questions](../../doc-first-agentic-workflow/references/owner-questions-and-close.md)).
Ids are cited from code comments, tests and ADR corrections; never renumber.
