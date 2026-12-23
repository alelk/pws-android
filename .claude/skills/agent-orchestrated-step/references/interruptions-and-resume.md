# Interruptions, resume, pauses and stop points

A long unattended run is interrupted. In the evidence runs (steps 79–81) sub-agents were cut off at
six stages — usage limits, API errors, sandbox restarts, network failures — and every one was
resumed with its work kept. The rule: **resume, never restart; inspect before resuming; log it.**

## A sub-agent is interrupted

1. **Inspect the tree.** `git status --porcelain`, `git diff --stat`, the stage file's notes so far.
   Half-written files exist; a compile may be broken in the middle of a rename.
2. **Resume with its own transcript** when the agent tool supports continuing a session (Claude Code:
   message the same agent; other tools: their resume command). The transcript holds what it intended
   next.
3. **Otherwise re-brief** with [the resume brief](../templates/briefs.md#5-resume): the original brief,
   the list of files already changed, the notes so far, "continue from here; do not redo what the diff
   shows; if a file is half-edited, finish it rather than rewrite it".
4. **Never start a fresh sub-agent on the original brief** over a dirty tree: it re-does the
   half-written files differently and the diff mixes two designs.
5. **Log**: "NN.k (<tier>; interrupted by <limit | API error | sandbox restart | network> and
   resumed)".

*Evidence:* `AUTONOMOUS-DECISIONS-step-79.md` "the sandbox restarted mid-stage; agent resumed, partial
work kept" (79.5), "interrupted twice (API error, sandbox crash), resumed" (79.8); step 81: 81.1, 81.3
(limit), 81.6 (network), 81.9 fixes (limit).

## The orchestrator loses its own context

Compaction, a session restart, or a new day. The run must be resumable **from files alone**:

| Source | Gives |
|--------|-------|
| the run log | kickoff answers, progress table, decisions, the last `Next:` line |
| stage files' statuses + notes | what each stage claims and left open |
| `git log --oneline <base>..` | what is committed, in which form |
| `git status` | what is not |

So: the progress row and `Next: NN.k (<tier>)` are written **when a stage ends**, not at the end of
the run; the base commit is in the log from the kickoff. On resume, re-read the log first, then verify
the last stage's claims (loop step 3) before launching the next one.

## The owner pauses the run

- Finish or stop the current sub-agent at a clean point (its notes written), do not launch the next.
- Log under "Pauses": "YYYY-MM-DD: paused at the owner's request after NN.k. Next: NN.k+1 (<tier>)."
- On "continue": log "Continued at the owner's command" with the new scope if it changed ("finish the
  whole plan").

*Evidence:* step 79 "pause after 79.2. Next — 79.3 (opus)"; step 80 "pause after the server half of
80.2. Next — client 80.2 (sonnet), then 80.3".

## Stop points and "stop and ask" conditions

Plans contain two kinds:

- **Stop points** ("stop after stage 8 for a look") — honoured unless the kickoff says otherwise;
  passing one is logged: "STOP POINT after 67.8 passed by your decision (do all 14)".
- **Conditions** ("if the bundle exceeds the ceiling — stop and ask") — when met with the owner away:

| The consequence | Do |
|-----------------|----|
| reversible by reverting commits | continue **isolated**: the stages that cause it in their own commits; a `!!!` entry with the measured number, the limit and the revert recipe ("revert 67.11 + 67.12"); do not "fix" it by cutting scope the plan promised |
| irreversible (data loss, a published contract, money, a credential) | stop; log what was reached and what is waiting |
| unclear | treat as irreversible |

*Evidence:* STEP-67-NOTES — web bundle ceiling: "the plan says stop and ask; the owner is away;
decision: 67.9–67.10 (server) proceed, 67.11/67.12 proceed and are MEASURED, the overrun is recorded
in bold here and in the commit — reverting one commit undoes it. The ceiling is yours." It became item
1 of the closing priority list.

## Things the sandbox cannot do

Decided at the kickoff: "do what is possible in the sandbox; the rest is *not run*". A check that
cannot run (stand rehearsal, a real provider key, a browser walk, a bundle measure killed by memory)
is never replaced by a smaller one silently; it goes into the close stage's "not run" list
([DFW close](../../doc-first-agentic-workflow/references/owner-questions-and-close.md)).
