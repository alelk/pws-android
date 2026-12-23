# Ways to break it, and one lock per way

## Enumerating ways

A way is a **concrete implementation an executor could plausibly write** — not "a bug". Write it so
that a reader can picture the diff. Three to six; five is the usual number, not a rule. Look in four
directions:

| Direction | Question | Example |
|---|---|---|
| Implementation | Where would the natural code put it, and why is that wrong? | the audit row written inside the use-case next to `ensure` — rolled back with the refusal |
| Omission | What is easy to leave out because nothing reminds you? | a kind added to the closed enum, no route wrapped; a fourth site not moved to the keep-writes runner |
| Future change | What will tomorrow's change bypass? | a new table with `member_id` and no `tenant_id`; a new background `discover*` query |
| Executor behaviour | What will the executor do when the lock goes red? | "fix" the lock by changing its expectation; revert the default at the first unclear red |
| Out of process | What only a browser, a stand or an operator shell sees? | CSP without `wasm-unsafe-eval`; an operator command that changes a password and leaves no row |

Ways with two exits deserve their own line: a route that refuses for two different reasons where
only one is the event (a replayed refresh token revokes the chain and must be recorded; an expired
one is noise).

## Lock types

| Type | Sees | Typical form |
|---|---|---|
| Real-database test | commit/rollback, RLS, grants, constraints | use-case or route on Testcontainers; read the row in a separate transaction as the superuser when RLS would hide it |
| Route test | the composition: auth, buckets, wrappers, error mapping | `testApplication`, assert status **and** the side effect |
| Fitness / source scan | who may name a port, closed lists, conventions | scan `src/*Main`, whole-word match, exact-equality ratchet `Map<item, reason>` |
| Catalogue census | every table/column/route/function, including tomorrow's | walk `pg_catalog`, the live routing tree, reflection over a port's `discover*` |
| Closed inventory | a classification that must be complete before a change | `tx-sites.md` with a class per call site; "the change does not start while a '?' remains" |
| Fault injection | fail-open/fail-closed promises | a DB trigger that refuses inserts for one tenant; storage failing after the first file |
| Process lock | ways no test can see | fresh-context adversarial re-check; one named manual scenario item |

Test forms in detail: [`kotlin-testing-strategy`](../../kotlin-testing-strategy/references/security-boundaries.md),
[`architecture-fitness-tests`](../../architecture-fitness-tests/references/principles.md).

## The ways × locks table

Every way has at least one lock; a lock may close several ways. An empty row means the plan ships the
way. Put the table in the plan ([`templates/mine-section.md`](../templates/mine-section.md)):

| Way | Lock | Type | Pair | Floor / beacon | Red proof (break) |
|---|---|---|---|---|---|
| row inside use-case | `RefusalRowsTest` | route + real DB | success leaves one `Ok` row | 3 doors walked | move the write into the use-case |
| kind without route | `SurfaceMarkerTest` | live routing tree + closed list | — | ≥ N routes on the tree | add a kind, wrap nothing |

## Preserving vs demanding locks

- **Demanding** — today's behaviour is the defect (the row is not there). Red by meaning today, so it
  waits as `PENDING(x.k)` until the building stage.
- **Preserving** — today's behaviour is right and the step's change threatens it (the counter that
  must survive a refusal before a rollback default flips). Green today; proven red by simulating the
  naive change locally (move one site to the rolling-back runner, see red, restore). It is never
  `PENDING`; it must stay green on every stage.

A step that flips a default needs mostly preserving locks **plus the reverse direction**: tests that
the roll-back class really rolls back after the flip (demanding, `PENDING`).

## Pairs

Every lock that says "no" has a twin that says "yes" with the same setup:

| Lock | Pair |
|---|---|
| a stranger is refused | the owner / right role / live dependency gets the same answer as before |
| nothing of the erased one is left | the neighbour (sibling, other tenant) has every count unchanged |
| the erased one's words are gone | the skeleton that must stay (facts, ledgers, counts) is intact |
| the refusal leaves a row | the success leaves exactly one row |
| a failing journal does not block | a live journal writes the row, no error logged |
| the roll-back class rolls back | the keep-writes class keeps |

Acceptance counts both: the close stage tabulates refusals and pairs per stage, and pairs ≥ refusals
(or each missing pair has a reason). *Evidence:* step 78 close — about 151 refusals, about 160 pairs.

## Naming

`"<stage>.1 lock <n> [guard|pair|neighbour|skeleton] [PENDING(<stage>.<k>)]: <the claim in words>"`

A red build then points at the plan: `81.1 lock 1 pair: …` says which mine, which way and which half.
Keep the number stable through the step; risks use `risk <n>`.

## Unnamed ways

Locks cover the ways the plan thought of. The rest go to a **hostile re-check** before close: a
fresh-context agent with an adversarial brief and no executor notes, asked for reproducible
file:line findings ([`hostile-recheck`](../../hostile-recheck/SKILL.md)). Each finding is handled
like a lock: test first, proven red on today's code, then the fix, then its pair.

What re-checks typically find after green locks (reference project, step 81): a second door to the
same capability not wrapped; a gate checked at the request door but not at the last door before the
side effect (a withdrawn consent still let queued work reach the model); authority read from the
token instead of the database at one more route; a race between erasure and a background settle that
writes the erased words back. Feed these patterns into the next plan's ways list.
