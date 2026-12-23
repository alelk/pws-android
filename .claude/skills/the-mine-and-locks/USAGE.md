# Usage — The Mine and Its Locks

The method runs across a whole step: the plan names the mine, stage x.0 counts, stage x.1 writes the
locks, the building stages switch them on, the close proves nothing waits. Stage layout and the
executor protocol → [`doc-first-agentic-workflow`](../doc-first-agentic-workflow/references/step-plans.md).

## 1. In the plan: profile the mine

1. List three to five candidate silent defects of the step. For each ask: would any existing test,
   screen or log show it within a week? Keep the ones that would not.
2. Pick one by irreversibility and structural cause; the others become "risk two", "risk three"
   with the stage that handles each.
3. Write the profile sentence: obvious test green, what looks right, what is missing — and **why we
   are blind**, with file:line ([`references/profiling-the-mine.md`](references/profiling-the-mine.md)).

## 2. In the plan: ways and locks

1. Write three to six ways as plausible diffs, looking in five directions: implementation, omission,
   future change, two-exit doors, executor behaviour / out of process.
2. Give each way a lock. Choose the type from the blind spot: real DB when the fake hides it,
   superuser census when RLS hides it, catalogue walk when a list would go stale, source scan when the
   rule is "only X may name Y", fault injection for fail-open promises, a closed inventory for a
   change that must classify every site first ([`references/ways-and-locks.md`](references/ways-and-locks.md)).
3. Mark each lock **demanding** (red today, `PENDING(x.k)` with the building stage) or **preserving**
   (green today, must survive the change).
4. Give every "no" its pair; every absence lock its neighbour and skeleton; every lock that walks
   something its floor.
5. Name the one manual scenario item and the lenses left to the hostile re-check.
6. Fill [`templates/mine-section.md`](templates/mine-section.md); check every way appears in the table.
7. In "Acceptance", add: `grep -rn "PENDING(x\."` → empty; floors met; pairs ≥ refusals per stage.

## 3. Stage x.0: count

The inventory stage counts what the locks will walk (tables, columns of a type, routes per auth kind,
main sources, `discover*` functions, beacon-able text columns) and records today's answers the guards
will pin (status codes, closed-list contents). It flags plan assumptions that today's code
contradicts — before a lock is written on them.

## 4. Stage x.1: write the locks (tests only)

Use [`templates/locks-stage.md`](templates/locks-stage.md) for the stage file and
[`templates/MineLocksTest.kt`](templates/MineLocksTest.kt) for the shape of a spec.

1. Shared support first: stored-value constants in one file, superuser readers, the **seam** function
   with today's placeholder body.
2. Guards: pin today's answers, assert floors, print the numbers.
3. Demanding locks: reach future classes/tables/markers **by name**; write the full assertion; run;
   park as `xtest` with the marker.
4. Preserving locks: enabled; simulate the naive change locally, see red, restore.
5. Prove red **by meaning**: if a lock is red only on `relation does not exist` /
   `ClassNotFoundException`, run again with a temporary scaffold in the test; where cheap, run against
   the naive implementation in the seam ([`references/red-proof.md`](references/red-proof.md)).
6. Write one notes line per lock; the recipe for each proof deferred to the building stage; any
   pre-existing test that went red; any expectation the plan did not settle (open question, with the
   stage that must answer it).
7. Gate green with the locks parked; `git diff --stat` shows tests only.

## 5. Building stages: switch on

1. Change the seam body to call the real thing.
2. `xtest` → `test`, remove the marker and comment, for this stage's `PENDING(x.k)` only.
3. Make them green by production code. An assertion change is a plan correction with a reason.
4. Run the deferred red proofs; one line each in this stage's notes.
5. Count this stage's refusals and pairs into its notes.

## 6. Close

1. `grep -rn "PENDING(x\."` → empty.
2. Every lock has a red line in some stage's notes; list those that do not.
3. Copy the floors and the refusal/pair table into the acceptance.
4. Walk the manual scenario item.
5. Run the hostile re-check ([`hostile-recheck`](../hostile-recheck/SKILL.md)); each finding: test
   red on today's code → fix → pair; or an owner question.
6. Feed what the re-check found into the next plan's ways (the classes of defect locks missed).

## 7. Verify

[`checklists/mine-checklist.md`](checklists/mine-checklist.md).
