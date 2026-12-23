# Mine and Locks Checklist

## Plan

- [ ] The mine is one defect, named in the user's words (not a component)
- [ ] The profile names the obvious test that stays green and what looks right
- [ ] The profile names **why we are blind**, with file:line (fake without transactions, RLS context, refusal-only tests, plan's list, one door)
- [ ] Other candidates are risks, each with its stage and test
- [ ] 3–6 ways, each a plausible diff; at least one omission and one future-change way; executor behaviour considered
- [ ] Ways × locks table: every way covered; each lock has a name, a type, a place
- [ ] Each lock marked demanding (`PENDING(x.k)` + building stage) or preserving
- [ ] Every "refused" lock has a pair; every absence lock has a neighbour (and a skeleton where facts stay)
- [ ] Every lock that walks something has a floor or a beacon
- [ ] Locks walk the catalogue / live tree / source tree, not a list copied into the plan
- [ ] One manual scenario item named, with its query or command
- [ ] Lenses for the hostile re-check named
- [ ] Acceptance includes: no `PENDING(x.` left; floors met; pairs ≥ refusals

## Stage x.1

- [ ] No production file changed (`git diff --stat` shows tests and test resources only)
- [ ] Guards green; they pin today's answers and print the floors' numbers
- [ ] Future classes / tables / markers reached by name; spec compiles on today's code
- [ ] One seam function per driven feature; today's body documented
- [ ] Demanding locks parked with `[PENDING(x.k)]` in the name and `// PENDING(x.k)` above
- [ ] Each demanding lock proven red **by meaning** (scaffold run where the first red was a missing table/class)
- [ ] Each preserving lock proven red by simulating the naive change
- [ ] One notes line per lock: commit, break, verbatim failure
- [ ] Deferred red proofs carry their exact recipe and the stage that runs it
- [ ] Pre-existing tests that went red in the red runs recorded
- [ ] Expectations the plan did not settle raised as open questions with the stage that must answer

## Building stages

- [ ] Only this stage's `PENDING(x.k)` switched on; seam body changed, assertions not
- [ ] Any assertion change recorded as a plan correction with its reason
- [ ] Deferred red proofs run and recorded
- [ ] Refusals and pairs counted in the notes
- [ ] No fixture makes a lock green for a foreign reason (the path under test is actually reached)

## Close

- [ ] `grep -rn "PENDING(x\."` → empty
- [ ] Every lock has a red-proof line in some stage's notes
- [ ] Floors and the refusal/pair table copied into the acceptance
- [ ] Manual scenario item walked (or listed under "not run")
- [ ] Hostile re-check done; each finding: red test → fix → pair, or an owner question
- [ ] Defect classes the re-check found are noted for the next plan's ways
