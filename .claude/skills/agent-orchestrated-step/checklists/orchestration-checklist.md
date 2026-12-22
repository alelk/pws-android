# Orchestrated step — checklist

## Before the first launch

- [ ] The plan is `stable`; the step is large enough to orchestrate (~8+ stages or several layers)
- [ ] Kickoff answers recorded, dated: scope, plan decisions, sub-agents and tiers, commit authority (form, author, trailer, push), beyond-plan rule, stop conditions, what the sandbox cannot run
- [ ] Run log created from the DFW skeleton; `git check-ignore -v <log>` prints the exclude rule
- [ ] Base commit written in the log
- [ ] The plan's "Sub-agents" table: per stage the sub-agents, mode, tier; main-agent stages named
- [ ] Ownership per writer stage (globs) and the step's **shared files** list; request format stated
- [ ] Verbatim briefs for inventories, mechanics and re-checks are in the plan
- [ ] The constrained gate (if the sandbox needs one) is written in the step README

## Every stage

- [ ] Open questions the stage needs were decided (logged `O-NN.k-n`) or asked **before** the launch
- [ ] Brief = files + closed decisions quoted + owned globs + answer form + forbidden list; no "read the plan"
- [ ] No two sub-agents building at the same time; parallel writers only on disjoint ownership
- [ ] After the answer: `git status` checked against ownership; shared files untouched except applied requests
- [ ] Diff skimmed for weakened/disabled tests, unexplained allow-list entries, leftover TODOs
- [ ] Gate re-run **by the orchestrator** (touched modules + all locks; full gate after a junior-tier stage), output in a log file
- [ ] Every lock the stage turned on has a red proof in the notes
- [ ] Executor decisions triaged: accepted (by id) / overturned (reason) / left to the owner
- [ ] Shared-file requests applied in one pass, gate green again
- [ ] No red carried forward: a red not of this stage fixed in its own commit (logged) or the run stopped
- [ ] Retries logged with their cause; an intermittent test is an owner question
- [ ] `stage-commit-check.sh` passed; commit in the authorised form exactly (or "uncommitted" logged)
- [ ] Progress row (status, commits, tier) and `Next: NN.k+1 (<tier>)` written now, not at the end
- [ ] Producer stages wrote "For the next stage"; consumer briefs point at it

## When something breaks

- [ ] Interrupted sub-agent: tree inspected, resumed (transcript or resume brief), "interrupted by X and resumed" logged
- [ ] Orchestrator context lost: state rebuilt from the log, stage statuses and `git log <base>..`; last stage's claims re-verified
- [ ] Owner pause: logged with the next stage and tier; continuation logged with its scope
- [ ] A "stop and ask" condition with the owner away: reversible → isolated commits + `!!!` entry with number and undo recipe; irreversible → stopped

## Close and end of run

- [ ] Re-checkers launched in a fresh context, senior tier, with plan + code only (no notes, no log, no commit messages)
- [ ] Findings triaged in a scratch file and copied into the close file; fixes red-first by a senior sub-agent
- [ ] Close stage done per DFW (scenario, acceptance numbers, "not run", consolidated questions)
- [ ] Log ends: "Step NN closed", **For you first** (top five), pointer to the close file's questions
- [ ] Defects found outside the step are listed with `file:line`, not silently fixed
- [ ] Nothing pushed or opened as a PR unless the kickoff authorised it
