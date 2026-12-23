---
status: todo
owner: <owner>
updated: <date>
related: [ ../step-NN-<slug>.md, README.md, inventory.md ]
---

# Stage NN.1 — the mine's locks

The task of this stage is the section "NN.1 — the mine's locks (tests only)" of the
[main plan](../step-NN-<slug>.md); the mine, its ways and decisions are there, and the executor does
not revisit them.

## Scope

Locks 1–N of the mine are written against today's code. Guards are enabled and green; demanding locks
are written in full and parked as `xtest` with `[PENDING(NN.k)]` in the name and `// PENDING(NN.k)`
above; preserving locks are enabled and green. Plus the tests of risks that are red today: <list>.

**No production file is changed.** Only test sources and test resources (fixtures, beacon templates).

Input from the inventory (NN.0): <today's answers the guards pin (e.g. "the lock answers 423, not
429"); the numbers the floors are set from (tables, columns, routes, sources); the closed lists'
current contents>.

## Done when

- Every lock of the plan's table exists under its name; every way is covered.
- Guards green; `./gradlew build` green with the demanding locks parked.
- Each demanding lock proven red **by meaning** (a second run with a temporary scaffold where the
  first is red only on a missing table/class); each preserving lock proven red by simulating the
  naive change; one line per lock below.
- Locks that cannot be broken today carry the exact red-proof recipe for stage NN.k.
- `git diff --stat` shows test files only.

## Executor notes

**Status:** <ready (date)>. Production code not touched.

### Files

| File | What |
|---|---|
| `<...>TestSupport.kt` | shared: stored-value constants, superuser readers, the seam `<doThingNow>` |
| `<LockOneTest>.kt` | lock 1: guard (green), N demanding (wait), N pairs (wait) |

### How the locks reach what does not exist yet

<By name: `Class.forName("…")`; raw SQL table/column names; routing-tree node text; source regex.
The seam `<doThingNow>(…)`: today's body is <the nearest product behaviour / the naive implementation>;
NN.k changes only the body.>

### Tests

`grep -rn "PENDING(NN\." <modules>`

| Test | Now |
|---|---|
| `NN.1 lock 1 guard: …` | green |
| `NN.1 lock 1 [PENDING(NN.k)]: …` | `xtest` |
| `NN.1 lock 1 pair [PENDING(NN.k)]: …` | `xtest` |

Total: <n> tests, <g> guards green, <p> waiting for NN.k.

### Numbers (floors against an empty walk)

<Measured on <commit>: tables 53 (floor 50), columns 191 (floor 120), matches before 252 (floor 200);
beacon rows 18 in 13 columns of 10 tables (floor ≥ 12 in ≥ 8); sources 1 400 (floor 500).>

### Proven red

On `<commit>` + this stage; each parked test enabled, run, parked again.

1. As is: <lock → verbatim failure, shortened>.
2. With the scaffold (<what was created temporarily; removed>): <lock → failure on the claim>.
3. Against the naive implementation in the seam (<what it does>): <lock → failure>.
4. Pre-existing tests that went red in these runs: <test → what it reveals>.
5. Deferred to NN.k (nothing to break today): <lock → the exact break and the expected failure>.

### What NN.k switches on

<Per stage: the tests (`xtest` → `test`, marker removed), the seam body, the schema/columns/values the
locks expect. Expectations the executor could not settle → open questions below.>

### Executor decisions (the plan did not close them)

1. **O-NN.1-A.** <decision, why reversible>.

### Open questions

- **O-NN.1-1 (NN.k).** <what the locks require that the plan does not give; recommendation>.
