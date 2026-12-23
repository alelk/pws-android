# Hostile Re-check Checklist

## In the plan (before any code)

- [ ] The step needs a re-check (adds/changes a protection, an access check, an audit trail, an erasure or export, a privacy boundary, a budget, a rollback rule) — or the plan says why not
- [ ] Each lens is one property with 4–6 concrete ways it could fail, plus one "Separately:" hunt
- [ ] Lenses drawn from the mine's ways, the plan's risks, the attacker personas, earlier findings and deferred owner questions
- [ ] Two promises of different shape → two lenses, two re-checkers in parallel
- [ ] Prompts written **verbatim** in the plan, with "assume the author was wrong", "only what reproduces: `file:line` and a three-line scenario", "an empty answer is allowed"
- [ ] Input named per kind: plan + code (step lens) · review + code, no plan (review re-play) · inventory + code (refutation)
- [ ] The sub-agents table has the row: fresh context, same tier as the orchestrator, parallel
- [ ] Acceptance item: "empty answer, or every finding closed by a red-proven test or recorded as an owner question"

## Running

- [ ] After the last build stage, gate green, before the close scenario and acceptance numbers
- [ ] Fresh context; not the executor, not an orchestrator context that read the notes
- [ ] Same model tier as the orchestrator
- [ ] Brief lists the files to read and the files **not** to read (stage notes, run log, step commit messages)
- [ ] Re-checker reads only: no edits, no build, no commits
- [ ] Answers kept verbatim; ids prefixed by lens (A1, B1 …); "empty" recorded as a result

## Triage

- [ ] Every finding traced through the code by the orchestrator; untraceable ones marked "not reproduced" with a reason
- [ ] Every finding has one fate: fix · owner question · reject (names the rule it would break) · by design (pinned by a test)
- [ ] For each fix: "where else does this shape occur?" answered; the remainder named as an owner question
- [ ] Triage written to a scratch file as it happens

## Fixing

- [ ] One test per finding, named by its id (`"NN.N B3: …"`), at the layer where the defect lives
- [ ] Each proven red on today's code (fix removed by one or two lines), failure message recorded
- [ ] Pair for every protection (`"NN.N B3 pair: …"`): the legitimate party not refused, the neighbour intact
- [ ] Old tests turned red by an honest new answer: fixtures fixed, assertions never weakened; each noted
- [ ] Latent defects found next to a finding fixed under it with their own red line
- [ ] Gate once after all fixes, output to a file

## Recording

- [ ] Close note section "Hostile re-checks": per finding — what, fate, tests with red lines, fix, residue
- [ ] Run log: one line per re-check (counts, model), decisions not in the plan, interruptions/resumes
- [ ] Owner questions consolidated with the step's others
- [ ] Rules the findings taught written into the area's doc (the next lens is drawn from there)
- [ ] Skipped re-check → a waiver line (who, why, what replaces it)
