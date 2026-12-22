# Idempotent Create — the command carries the new id

## Why

A create over a flaky network is retried: the request succeeded but the response was lost, or
an offline queue replays it. If the server assigns the id, the retry creates a **second** row.
If the client assigns it, the retry is recognisable: same id → same answer.

## Protocol

1. The client generates a UUIDv7 and sends it as `id` in the create request.
2. The use-case looks the id up **before any write**:
   - absent → normal create (events emitted);
   - present and the stored row matches the request (`sameRequest`) → return it, **no events**;
   - present but different → `Conflict` (someone reused an id — a client bug).
3. Two truly concurrent creates that both miss the lookup meet at the primary key; the loser gets
   `AlreadyExists` and its retry lands in case 2.
4. Transport answers `201` for a fresh create and the same body for the replay (a replay may
   answer `200`/`201` consistently — pick one and document it).

## Helper (commonMain)

```kotlin
internal suspend fun <T> Raise<DomainError>.insertOrExisting(
    entity: EntityKind,          // closed enum, see either-error-handling.md
    id: String,
    reread: suspend () -> Either<DomainError, T?>,
    sameRequest: (T) -> Boolean,
    insert: suspend () -> Outcome<T>,
): Outcome<T> {
    val existing = reread().bind() ?: return insert()
    ensure(sameRequest(existing)) { DomainError.Conflict(entity, id) }
    return Outcome(existing, emptyList())
}
```

Usage — compare the **whole normalised request**, one expression:

```kotlin
/** What a person sent, normalised. Built from the command and, on replay, from the stored row. */
data class CreateTaskRequest(val createdBy: MemberId, val spec: TaskSpec, val assigneeId: MemberId?, val dueAt: Instant?)

either {
    val request = command.toRequest()                       // defaults the client did not name stay null
    insertOrExisting(
        entity = EntityKind.Task, id = command.id.value,
        reread = { tasks.findById(command.tenantId, command.id).orAbsent() },
        sameRequest = { it.toRequest() == request },        // one data-class ==, never a field list
    ) {
        val saved = tasks.insert(buildTask(command)).bind()
        val events = listOf(TaskCreated(saved.tenantId, saved.id, now, actor))
        outbox.append(events).bind()
        Outcome(saved, events)
    }
}
```

## Why look up first instead of "insert, catch duplicate, re-read"

In PostgreSQL a failed `INSERT` aborts the transaction — the re-read cannot run in it, and the
tenant setting is gone with the rollback. And a create that *debits or reserves* something before
inserting must not do that twice. Lookup-first keeps the whole thing in one clean transaction.

## Rules

- **`sameRequest` compares the whole normalised request**: a data class of what the person sent,
  built once from the command and once from the stored row, compared with `==`. A comparison of
  "author + title" answers *success* to a replay that changed the price, the rhythm or the dates. The
  offline queue then believes the new body was stored. Evidence: family-planner DR10, 6 creates of
  22 answered a different body with the first row.
- **Normalise, don't widen.** Server-filled defaults are compared only if the command named them;
  values the server derives (a home inherited from a programme) are left out of both sides.
- **Attachments and other child rows are part of the request.** A replay that sends other files
  must be `Conflict`. The extra read happens only on the replay path, which is rare, so it costs
  nothing on the normal path.
- **A row edited since creation answers `Conflict` to a late replay.** This is correct: the replay
  can no longer prove that it is the same request. The client treats `409` on its own queued create as
  "re-read", never as "retry".
- A replay emits **no events** — nothing happened.
- The client keeps the generated id until it sees a definitive answer; a `409 Conflict` on replay
  means "your id collided with something else", not "already created".
- **A lock that every `sameRequest` is one comparison** (a source scan: the lambda body is
  `it.toRequest() == request` or listed in an exceptions map with a reason). A new create does not
  slip back to a field list.
- Test it: create twice with the same id → one row, one event; the same id with *each* defining field
  changed → `Conflict`.

## Replaying a command that is not a create

A direct terminal command, such as "mark done" with an expected version, cannot be replayed through
CAS. After the first call succeeds, the version has moved, and the retry gets `409` for work the
same person already did. When the aggregate is already in the target state **and the stored actor of
that transition is the same actor**, answer the current state. If another person did it, keep the
refusal. The evidence project answers `422` there, because another adult closed the task first.
