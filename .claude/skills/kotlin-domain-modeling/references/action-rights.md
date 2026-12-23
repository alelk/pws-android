# Action rights — one function decides, everyone asks it

## The defect

"May this person do this to this aggregate?" gets written in several places:
- the use-case's `ensure(...)`;
- the projection that tells the client which buttons to draw (`actions` in the DTO);
- counters and badges ("3 waiting for you");
- the "waiting for me" list;
- thread or file access;
- a drag-and-drop move;
- a timer that "takes the task into work" on the side.

Each copy is correct on the day it is written. Then a step changes one of them. The button shows
and the use-case answers `403`, or the API allows what no button offers, or a counter counts work
that nobody can do.

The evidence project collected **139 `Forbidden` refusals in 100 files** for one aggregate before it
noticed this, and more than ten defects of the same kind across three steps. Its hostile re-check
then found four more **side doors**: a timer, a board move, a generic `/conversations/{id}` route,
and a card builder that forgot the clock. Each of them had decided rights without asking the
function.

## The shape

```kotlin
enum class TaskAction { Start, Unstart, MarkDone, SubmitReport, Decide, Cancel, Reopen, /* … */ }

/** Everything any rule reads. Built by ONE function per source; see "Facts". */
data class TaskFacts(
    val status: TaskStatus,
    val assigneeId: MemberId?,
    val assigneeRole: Role?,
    val mode: ReviewMode,               // already resolved for the doer
    val attemptAuthorId: MemberId?,
    val awardsOnAcceptance: Boolean,
    val activeAdultIds: Set<MemberId>,  // the roster: never a constant fallback
    val dueAt: Instant?,
    val now: Instant,                   // from the same Clock the use-case reads
    // …
)

sealed interface Refusal {
    data class Forbidden(val reason: ForbiddenReason) : Refusal
    data object Unavailable : Refusal  // the state does not allow it, whoever asks
}

object TaskRights {
    /** null = allowed. `when` without `else`: a new action does not compile until it is decided. */
    fun refusalOf(action: TaskAction, facts: TaskFacts, actor: ActingMember): Refusal? = when (action) {
        TaskAction.Start -> /* … */
        TaskAction.MarkDone -> /* … */
        // …
    }
}
```

- **A pure function, next to the state machine.** It answers *who may*, and the state machine
  answers *what may follow what*. It takes no ports and no clock: everything it reads arrives in
  `facts`.
- **It returns a refusal, not a boolean.** The use-case raises that same reason, and the
  projection hides the button for it. The screen and the API then give the same reason.
- **`when` without `else` over a closed action set.** A new action is red until someone decides it.

## Who asks

| Caller | How |
|--------|-----|
| every use-case that changes the aggregate | first statement after reading it: `TaskRights.refusalOf(action, facts, actor)?.let { raise(it.toDomainError()) }` |
| the projection (`actions` in the DTO) | `TaskAction.entries.filter { refusalOf(it, facts, viewer) == null }`, then sort for display. The projection decides **order**, never **rights** |
| counters, badges, "waiting for me" | the same call; a count is "cards whose action is allowed for this viewer" |
| a move/drag that is really an action (drop on Done = mark done) | ask the action it stands for |
| a side effect that changes status (a timer that starts the task, an import that closes) | ask the action it performs; if refused, do the side effect without the transition |
| generic routes over a sub-resource (`/conversations/{id}`, `/files/{id}`) | the same access function as the specialised route (`ThreadAccess.mayRead`), chosen by the sub-resource's kind |
| the live channel deciding who hears about a change | the same read predicate |

## Facts

- **One builder per source**: one from the aggregate (`Task.toRightsFacts(roster, now)`) and one
  from the read model (`BoardCard.toTaskFacts(now)`). Two builders are two copies. Each one is
  covered by the parity test, so a field missing from one of them turns the build red.
- **Every input is explicit, including `now`.** A builder that leaves `now = null` and a rule that
  treats `null` as "before the deadline" let the card offer what the use-case refuses after the
  deadline.
- **No constant fallbacks.** Take "is there another active adult" as an example. If one path
  passes the roster and another falls back to `true`, the two disagree. If there is a fallback, a
  test lists every production path that leaves it unset.

## The actor comes from the database

The role in an access token lives for its whole lifetime: a deactivated admin keeps acting for 15
minutes. The transport's door reads the acting member by the token's `memberId` with one
primary-key `SELECT` on every tenant route. A member that is missing or not `Active` gets `401`,
with the same code as an expired token. The role passed into commands is the role from the
database. → [`ktor-auth-sessions`](../../ktor-auth-sessions/SKILL.md).

## Edit scopes are allow-lists

"A child may edit their own task except points, obligation, …" is a deny-list. The next field
added to the entity is editable by default. Write the scope as an **allow-list** instead, and keep a
classification table of every field of the entity and its specs (`field → allowed for scope X?`).
A test reflects the fields, so a new field is red until it is classified.

## Locks

| Lock | What it proves |
|------|----------------|
| `RightsParityTest` | A generator walks status × mode × viewer relation × role × price × roster × attempt author × deadline. For each action: solver allows ⇔ use-case (on fakes) does not refuse with that reason. Actions with no own use-case are in a map with a reason |
| `FieldsAreClassifiedTest` | Every property of the entity and its spec classes is in the classification table |
| door walk | every tenant route on the live routing tree sends a deactivated member's token and gets `401` |
| a source guard | names the files allowed to construct the refusal type, so a use-case cannot write its own `Forbidden` for the aggregate |

## When to introduce it

- **Introduce it when the server starts telling the client what is allowed** (an `actions` list), or
  when a second place decides the same right. Rights decided on the server and in the client are
  two copies, and they drift.
- **Not before.** An aggregate with three refusals and no server projection is fine with `ensure`
  in its use-cases. Write the solver when the second copy appears, and before it ships.
- Move aggregates to the pattern one at a time, each with its own parity test. Do not build a
  generic "rights engine" for all of them.

Evidence: family-planner ADR 0151 (step 124: `TaskRights`, `ThreadAccess`, the door,
`TaskEditScope.Own` as an allow-list) and the step 124 re-check findings R124-L1-1…4: a timer, a
generic thread route, a board move and a card builder without `now`.
