# Day one vs later — what to get right first, what to keep simple

"Do it properly from the start" and "start simple, refactor later" are both right, for different
things. The question is not how clean the code is. The question is **what a mistake leaks into**.
A retrofit costs what that leak costs to undo.

## The criterion

| A mistake here leaks into… | Retrofit means… | So |
|----------------------------|-----------------|----|
| **stored data**: a JSONB shape, a column of free text, a recursive history, a stored derived value | a migration of live rows of unknown shape, a backfill, an audit | right on day one |
| **a published contract**: wire fields, error codes, idempotency, an offline client's queue | a coordinated client release; old clients in the field | right on day one |
| **a boundary**: who may act, who may read, which tenant | an incident with real people; a re-check every step | right **when the boundary appears** |
| **a ledger**: points, money, quota | compensating entries and a per-row audit | right on day one |
| **code behind one port, covered by a test** | a refactor in one place | simple first; change it when measured |

Everything in the first four rows is usually **cheap to write correctly the first time**. Often it
costs the same as the wrong version: a code instead of `toString()`, `==` on a request instead of
two fields, `eras: [...]` instead of `before: {before: …}`. The last row is where "proper from the
start" really costs something, so keep it simple there until there is a measurement.

## Day one — cheap now, expensive later

- **One concurrency model.** Pick one per product, for example a per-tenant write gate for small
  tenants ([`exposed-postgres`](../../exposed-postgres/references/transactions.md)), and do not
  build a second layer under it. Two models leave dead defences behind, and those defences are
  traps: a helper that calls `rollback()` and lets the block keep writing without a tenant.
- **A `Left` rolls back; only the runner rolls back.** ([`transaction-runner.md`](transaction-runner.md))
- **Idempotent create compares the whole normalised request**, and a direct terminal command
  can be replayed by the same actor ([`idempotent-create.md`](idempotent-create.md)).
- **Events carry the facts their consumers decide by** ([`domain-events.md`](domain-events.md)).
- **Stored failures are codes**, and `NotFound` names a closed kind ([`either-error-handling.md`](either-error-handling.md)).
- **Stored history is flat** (a list of eras with `since`), never nested. Derive values; don't
  store them ("one reader per rule").
- **A queue item with an external call is leased and counted.** It is leased, never claimed
  forever; it is counted, with backoff, and parked after N failures. The call is recorded in its
  own transaction, apart from its consequences
  ([`outbox-and-background-jobs`](../../outbox-and-background-jobs/references/queue-pollers.md)).
- **The acting member is read from the database at the door** once there is deactivation or a
  role change ([`ktor-auth-sessions`](../../ktor-auth-sessions/SKILL.md)).
- **Edit scopes are allow-lists**, and the entity's fields are classified
  ([`action-rights.md`](action-rights.md)).
- **Get the port's shape right; the body can stay simple.** A hot read's port takes the window,
  `listForBoard(tenant, from, through)` and not `listAll(tenant)`, even if the first adapter
  ignores `from`. Changing a signature later touches every caller and fake. Changing the body
  touches one file. Never write a hot query from the epoch (`LocalDate(1, 1, 1)`) or over "the
  whole queue" ([`exposed-postgres` / reads-that-do-not-grow.md](../../exposed-postgres/references/reads-that-do-not-grow.md)).

## Later — simple until a trigger fires

| Keep simple | Trigger to change | Then |
|-------------|-------------------|------|
| `ensure(...)` rights inside each use-case | **a second place decides the same right**: an `actions` list for the client, a counter, a second route | one rights function + parity test ([`action-rights.md`](action-rights.md)) |
| reads by id in a loop in a background pass | the statement count of the pass grows with the items, or the tenant write-gate hold time shows up | a batch port (`findByIds`), one read per pass |
| reading a whole aggregate's history to compute a number | a history-cost test shows growth (1 year vs 3 years) | a window with backward widening; a stored projection only for a value no window can give (e.g. "best ever streak") |
| one invalidation per event on a live channel | a burst reaches devices that cannot see the item | per-connection coalescing + visibility before/after |
| plain indexes | `EXPLAIN` on real volume | a covering `INCLUDE` index, a partial index for "live rows" |
| one aggregate on the rights pattern | the same defect found on a second aggregate | move that aggregate; never a generic engine for all |

## Two moments that are not "later"

1. **The second copy of a rule.** Extract the single function **before** the step that adds the
   copy ships. Waiting for the third copy is how the evidence project reached 139 refusals in 100
   files, with three copies already diverged.
2. **The last deploy before data cannot be lost.** Formats, vocabularies and stored history are
   free to change only until then ([`pre-deploy-schema-policy`](../../pre-deploy-schema-policy/SKILL.md)).
   Run a domain review before that deploy. Its question: **where does the architecture hold by
   discipline rather than by structure?** That means a rule kept by every author remembering it,
   rather than by a type, a single function or a failing test. Each answer becomes either a lock
   or a recorded decision to wait.

## Anti-patterns of "proper from the start"

- A generic rights engine, a workflow engine or an event-sourcing layer before there is a second
  consumer. The cost is concepts that every change has to go through, and they buy nothing yet.
- A projection table for every number. A stored projection is a second writer that can drift.
  Add one only when a window cannot answer, and give it one writer.
- Batching and caching before a counting test shows growth. Write the counting test first; it is
  cheap and tells you when.

Evidence: family-planner domain review 2026-12-07 (13 findings; "five places where the
architecture holds by discipline"), steps 123–124 that closed them, and the decisions not to
generalise `TaskRights` to habits, rewards and challenges, which have no server-side action list.
