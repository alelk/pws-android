# The data path: one owner, one typed border

Decide this **before the first screen** and install its locks in the same change. Rules about the
*shape of a file* (no ViewModel parameter, no `contract.*` import beside `@Composable`) stay green
while the *path of the data* rots underneath: in the evidence project (≈ 120k lines of UI) three
ViewModels kept their own copy of the same cards, wire DTOs sat in 21 state classes, ids and dates
travelled as strings, and refusals were dropped. Repairing it took a multi-stage refactoring.

```
server ─ wire DTO ─► one mapper per DTO ─► model ─► session store ─► ViewModel ─► Content(state, onEvent)
                     (features/model)               reads, live     screen state:
                                                    deltas, ALL     drafts, selection,
                                                    commands        request progress
```

## 1. One owner of server data

- A **session-scoped store** owns each piece of server data: the read, the live deltas, the cache
  invalidation **and the commands that change it** — the optimistic edit and its rollback included.
- A ViewModel `combine`s store state with its own local state. It never keeps
  `private var cards` fed by its own `observeSnapshot`.
- A command returns `Either`; the screen that issued it shows the refusal.
- Mine: the second screen copies the first one's load-and-edit code. Counters and neighbour screens
  then learn of an edit only from the next delta. Don't "extract a shared controller" over three
  copies — that adds a layer; move ownership into the store.

## 2. One typed border

- Each DTO becomes a model in **one** mapper, in one package (`features/model/` or `<area>/data`).
  Stores serve models, never DTOs. A per-screen `toOption()` / `toRow()` over a DTO is the defect:
  one project had the same member option declared four times.
- Past the border: value-class ids, `LocalDate` / `Instant`, domain enums. No `contract.*` in
  state classes, events, screen models or composables (`attachment.toDto()` inside a composable
  passes an import-only check).
- Requests (`…Request`) are built where the command is sent, from model values.
- Navigation routes may stay serialisable strings; the `Entry` types them once.
- Use the domain type when it fits; write a UI model when the domain type rejects unknown values or
  carries fields the client never sees.

Traps the compiler does not see:

| Trap | Rule |
|---|---|
| `"$id"`, `id.toString()` on a value class → `TaskId(value=…)` | wire, URL, storage keys and list keys take `id.value` |
| an enum value from a newer server | the field is `null` ("unknown"); one bad row drops that row, never the list; never throw |
| editing a thing with an unknown field | don't send a default back — omit the field or refuse to edit, else the client overwrites newer data |

## 3. The server states the facts

Whatever the server decides — an aggregate, a shelf, a count of days, which exception hid an
occurrence — it **sends**. The client never reassembles a response DTO from a list or re-implements
the rule (evidence: a rebuilt portfolio had one number always `0`, so a screen block was never
shown). Needed on screen and not sent → change the API. Client-side by right: optimistic moves,
undo, filtering and search over loaded data, layout rules, draft validation.

## 4. A refusal cannot be dropped

Folding an `Either` is not enough: `.fold({}, { removeRow() })` and `launch { api.patch() }` both
compile. Evidence: ten writes of one review screen reported success on every failure.

```kotlin
// build.gradle.kts of the client module and of the UI module
compilerOptions {
    freeCompilerArgs.addAll(
        "-Xreturn-value-checker=check",
        "-Xwarning-level=RETURN_VALUE_NOT_USED:error",
        // the same value thrown away as the last line of a `Unit` lambda — a separate diagnostic
        "-Xwarning-level=RETURN_VALUE_NOT_USED_COERCION:error",
    )
}
```

- `@file:MustUseReturnValues` on every client API file; `@MustUseReturnValues` on every command
  class over it.
- Discard on purpose with `val _ = …` and a comment saying why (ktlint's
  `backing-property-naming` rejects it; switch that rule off).
- The compiler misses an empty failure branch and `.onRight { }` alone — lock the former by a
  source rule.
- The flag is experimental (verified on Kotlin 2.4): after a Kotlin upgrade, check that a planted
  discarded call still fails the build.

## 5. One owner of time

- One session-scoped clock service: tenant zone, `now()`, `today`; the only place a zone id is
  parsed, with one fallback (`UTC`). If the server computes "today" for the tenant, use its value.
- Composables read it from a `CompositionLocal` **without a default**, so a preview or a new zone
  fails instead of silently showing device time. Screens that have no tenant yet (sign-in) take the
  device zone by an explicit, separately named path.
- `Clock.System`, `TimeZone.of` and `currentSystemDefault` outside it are violations.
- No `timezone: String` parameters through signatures.

## 6. No second way

- A change that introduces the new way **deletes the old one**: no fallback read (`thread ?:
  attempts`), no `Api? = null` dependencies that are optional only for tests (give tests fakes), no
  parameters kept "for callers that still name them".
- A new abstraction must replace at least two copies.
- A big screen is split by **state slices, one writer each**; controllers in separate files writing
  one shared `MutableStateFlow` split nothing.

## Locks

Source rules with ratchets, installed with the first screen (empty lists then; on an existing code
base, today's counts). Template:
[`UiDataPathRatchetTest.kt`](../../architecture-fitness-tests/templates/features/UiDataPathRatchetTest.kt).

| Lock | Forbids |
|---|---|
| dto-in-ui | `…Dto` / `…Response` in state, event classes and composable files |
| second-mappers | two `fun XDto.to…` for one DTO |
| string-ids | `id: String`, `xxxId: String` outside mappers and routes |
| parsing-off-border | date/instant parsing outside mappers |
| composables-with-data | `koinInject<…Store/Api>` in a composable file |
| device-time | `Clock.System`, `TimeZone.of`, `currentSystemDefault` outside DI and the clock service |
| empty-refusal | `.fold({}`, `ifLeft = {}`, `onLeft {}` |
