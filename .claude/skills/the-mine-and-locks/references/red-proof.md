# Red proof, switching on, closing

The mechanics of breaking one guard minimally and writing the recipe into KDoc are in
[`kotlin-testing-strategy` → red-on-broken](../../kotlin-testing-strategy/references/red-on-broken.md).
This file is the plan-level discipline: what each stage owes and what goes into its notes.

## Stage x.1: tests only

- No production file changes. The notes say so ("production code not touched"), and `git diff
  --stat` of the stage shows only test sources and test resources.
- **Guards** are green today. They pin what the lock relies on (the door answers `401 ×5` then `423`;
  the scan sees ≥ 500 main sources; the routing tree shows every credential route) and carry the
  floors. If a guard is red today, the plan's picture of today is wrong — stop and record it.
- **Demanding locks** are written in full, red by meaning, then parked: `xtest` / `@Disabled`, with
  `[PENDING(x.k)]` in the name and `// PENDING(x.k)` above, where `x.k` is the stage that builds the
  thing. One grep finds them all: `grep -rn "PENDING(x\." <modules>`.
- **Preserving locks** are green today and stay enabled.

## Compiling before the thing exists

The lock cannot import a class that stage x.3 creates. It reaches it by name:

| The future thing | How the lock reaches it today | Red today with |
|---|---|---|
| an enum / class | `Class.forName("…AuditKind")`, read `enumConstants` | `ClassNotFoundException` |
| a table / column | raw SQL by name as the superuser | `relation "…" does not exist` |
| a route marker | the routing tree's node text `(audit <code>)`, parsed by regex | missing column / no match |
| a port's callers | source text, whole-word regex | "files naming X: []" |
| the feature call | one **seam function** in the test file | the placeholder's wrong outcome |

The **seam** is a private function the locks call (`eraseDependantNow(tenant, member, root)`). Today
its body is "the nearest thing the product does" (switch the member off) or the naive implementation
(rows by `tenant_id` from the catalogue, then the tenant row). The building stage changes **only the
body** to call the real use-case, then flips `xtest` → `test`.

## Red by meaning, not by absence

`relation does not exist` proves the table is missing, not that the behaviour is wrong; an empty
table created by migration turns the lock green. So run a **second red pass** with a temporary
scaffold:

1. In the test (never in a migration), `CREATE TABLE IF NOT EXISTS …` / `ALTER TABLE … ADD COLUMN IF
   NOT EXISTS …` as the superuser, with the grants the runtime role will have.
2. Run every demanding lock. Each must fail on the claim: `rows: [] — expected one Refused row`,
   `the folder is still there`, `15 discover* returned the deleting tenant`.
3. Remove the scaffold; `git status` clean outside the stage's files.

Where a naive implementation is cheap, run the locks against it in the seam (the reference project's
erasure locks were run against "rows by `tenant_id`, then the tenant" and failed on the dependant's
account, the storage folder and FK order — each failure became a finding of the stage).

## Deferred red proofs

Some locks cannot be broken today because nothing exists to break. Their x.1 notes carry the
**exact recipe** for the building stage: "when the wrapper is green, move the write of
`ownership_transferred` into the use-case next to `ensure(passwords.verify(…))` and remove the wrapper
from the route; expect the refusal test red (`rows: []`) and the success pair green — that is the
mine's profile". The building stage runs it and puts the line into its own notes.

## The notes line

One line per lock, in the stage that proved it:

```
lock 3 → red on <commit> + <break>: "<failure message, verbatim, shortened>"; restored, green.
```

Also record:

- **Pre-existing tests that went red** in the red run — evidence that other behaviour leans on the
  same guard (step 76: an existing poller test needed the verdict written even when the card could
  not move — the argument for keeping that whole use-case on the keep-writes runner).
- **Locks whose teeth were proven another way** — when the intended break cannot make it red (the
  counter's transaction returns success; the refusal stands outside it), prove it by deleting the
  write and say so.
- **Tests green for a foreign reason** — a fixture that bypasses the path (no consent seeded, so the
  model is never reached and "no model call" is trivially true). Fix the fixture; note it.

## Switching on

The building stage:

1. changes the seam body if there is one;
2. turns each `xtest` into `test`, removes `[PENDING(x.k)]` and the comment;
3. makes them green by changing production code only.

If an expectation must change (the lock asserted `429`, the product answers `423` by an earlier
decision; a column name changed), it is a **plan correction**: the notes say "correction x.k" with the
reason, the plan text is amended, and the owner sees it in the close. Never silently.

## Close

- `grep -rn "PENDING(x\." <modules>` → empty.
- Every lock has its red line in some stage's notes; the close stage lists any that do not.
- Acceptance numbers (floors met, pairs ≥ refusals, closed-list sizes) copied from the notes.
- The hostile re-check ran; each finding has a test proven red, a fix and a pair, or is an open
  question for the owner.
