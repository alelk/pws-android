# API shaped by screens and intents

Lessons from a step that had to *rewrite* an already-frozen API because the first shape forced the
client to do the server's work: screens opened by waterfalls of 4–10 requests, day/week sums computed
by paging a ledger in the browser, multi-step sagas and `for` loops of PATCHes, mutation answers that
the client had to patch from an older copy. Design these in from the first endpoint.

## 1. One screen open = one read

- Every detail screen has **one `GET` that returns what it shows**. Related parts come through
  `?include=a,b,c` on the resource (`GET /goals/{id}?include=rollup,checkIns,projects`), not through
  extra endpoints the client has to stitch together.
- Sketch the screen's request list while designing the endpoint. More than one request to open it is
  a design bug, not a client problem.
- Included parts are computed **per entity**, not copied from the parent (a goal's projects each carry
  their own rollup, not the goal's). Test the included part against the standalone endpoint.
- An included list that can grow returns its own `nextCursor`; the client must never build or guess an
  opaque cursor or a "page size is 20" rule.
- Badges/counters are one cheap endpoint (`/me/counters`) that already contains what the badge and
  the first row of the "waiting for me" banner need. The client never downloads lists to count them.
- When a composite endpoint is replaced by a client composition (or removed), **list every field the old
  response returned** and say where each now comes from. A section that silently goes empty because
  nobody supplied its field is the usual regression.

## 2. Aggregates and age rules live on the server

- Sums for "today" and "this week", "stale after N days", "unattached", "how many are waiting" are
  computed in SQL or the domain and returned on the resource. A client that pages a list to add it up
  is wrong on the first family with more rows than pages.
- Period boundaries come from the tenant's timezone on the server; the client sends no date for them.
- A row and its reversal count by their own sign and date; cancel them only when **both** fall inside
  the window. Invariant to test: `cameIn − wentOut` equals the movement of the balance over the window.
- Detail views that need "the rows of this object" get a **filter on the list** (`?taskId=`), not a
  requirement to load the whole history first.
- Server reads that scan a list for a rule (stale tasks) must not read one page newest-first: the
  oldest rows are exactly what the rule wants. Page through, or filter in the query.

## 3. One intent = one request = one transaction

- A user intent that touches several rows is **one command**, not a client saga or a loop of calls:
  promote an indicator to a goal (create + re-attach projects + remove indicator), set a policy for
  all series of a programme, move N tasks between shelves, apply a starter plan.
- Either extend the existing route with an optional, typed field (`promotedFrom`, `seriesSchedule`),
  or add a batch route (`PATCH /tasks/placements`). Batch contract: 1..N items (state N), each with its
  own `expectedVersion`, duplicates refused, **all or nothing** (any conflict rolls back everything),
  one answer carrying the new versions of every item.
- Because a batch is atomic, the UI has no "N of M done" state. Don't build retry/partial UI, and
  don't ship the partial-result types "just in case" — they become dead code and dead strings.
- Validate in the command that the request still describes reality (the projects you re-attach still
  belong to the source goal) — otherwise a stale screen silently moves another user's work.
- Idempotent client ids still apply: a replay of the same command with the same ids returns the same
  result and creates nothing twice (starter plans re-run; spheres/goals found by their key).

## 4. A write answers with the full read shape

- Every mutation of a resource returns the **same view** the `GET` returns (computed fields included:
  allowed actions, effective modes, whose turn it is, who checks). The client replaces its copy by the
  answer and never merges fields from the previous copy.
- Build that view with **one function** shared by the list/board and the echo, and pin it with a
  parity test (echo == the board's card for the same task). Two builders drift.
- Rows that the next mutation needs must carry what it needs: if a lane/list row can be acted on with
  optimistic locking, the row carries `version` — no preliminary `GET` just to read it.
- If the echo cannot be turned into the client model (an unknown enum, a missing field), that is an
  error + refresh on the client, never "keep the old copy".

## 5. The server decides what the user may do

- The response carries the allowed `actions`; the client shows a button iff the action is present.
  When you write a screen, list every button and check there is a server action for it. A rule left on
  the client ("withdraw if submitted and I am the assignee") will eventually disagree with the server.
- An action must be emitted only where the screen can perform it, or the client grows a second
  condition ("Decide, but only in status X") — fix the server, don't compensate.

## 6. Tests that keep this honest

- Request-count test per screen: open → exactly N calls to the fake API.
- Atomicity test per command: the second item/step fails → nothing from the first remains
  (real database, RLS on); pair with "foreign tenant refused" and "own tenant allowed".
- E2E tests send **real DTO bodies**. A test that sends a guessed body and accepts `200|400|404`
  proves nothing; assert the exact status and the resulting state.
- Wire locks: request-only DTOs don't touch the response shape lock; every new response field does.
- Test servers must close their connection pools with the app; N `testApplication`s sharing one JVM
  otherwise exhaust the database's connections and look like random failures.
