# `ViewModel` + `StateFlow` + Koin

Every screen state holder is a multiplatform `androidx.lifecycle.ViewModel`, scoped to its
back-stack entry by `rememberViewModelStoreNavEntryDecorator()`
([`compose-navigation3`](../../compose-navigation3/SKILL.md)); removal from the stack cancels
`viewModelScope`.

## One request shape — and only that in common

```kotlin
data class Request(val loading: Boolean = false, val busy: Boolean = false, val error: ApiError? = null)

interface Async<S : Async<S>> {
    val request: Request
    fun withRequest(request: Request): S
    val loading: Boolean get() = request.loading     // what the screen was opened for → a loader
    val busy: Boolean get() = request.busy           // an action the PERSON started → a disabled button
    val error: ApiError? get() = request.error
}

data class GoalsUiState(
    /* the screen's own fields */
    override val request: Request = Request(),
) : Async<GoalsUiState> {
    override fun withRequest(request: Request) = copy(request = request)
}
```

No generic `UiState<T>` wrapper: screen states differ. One name per concept across the module —
`busy`, never `submitting`/`saving`/`isSaving` (a fitness test enforces it). Prefer this shape to
three `override val`s plus two abstract "started/finished" hooks: those become two `copy` blocks per
ViewModel and drift apart.

When fields genuinely differ per stage (a wizard, a form that becomes a confirmation), use a
sealed type instead: `sealed interface ResetUiState { Form(...); Sent }`.

## The one request block

The hand-written "raise flag → call → fold → lower flag" block is where the classic bug lives:
the failure branch forgets to lower the flag and the screen spins forever. It is written once, in
[`FeatureViewModel.launchRequest`](../templates/features/FeatureViewModel.kt):

```kotlin
launchRequest(
    call = { api.create(request) },
    flag = Flag.Busy,                              // Loading (default) | Busy | None
    then = { effects.trySend(GoalsEffect.Created) },
)
```

- The flag is up before the call returns, so a double press sees it.
- `record` is for the screen that keeps an action's refusal apart from a load failure, or where a
  failure is a field state (a `401` on sign-in means "wrong credentials") — never a second
  hand-written block.
- No `runCatching`, no `try/catch` — the client already returns `Either`.
- Constructor dependencies are required. `api: Api? = null` "for tests" is a hidden second
  behaviour; tests pass fakes.

## Effects

```kotlin
private val mutableEffects = Channel<GoalsEffect>(Channel.BUFFERED)
val effects: Flow<GoalsEffect> = mutableEffects.receiveAsFlow()
```

Navigate-once, show-snackbar-once, "moment of success" — collected in the Entry with
`LaunchedEffect(viewModel)`. Effects carry typed keys (`UiMessage.Saved`), never localised text.

## Koin

```kotlin
viewModelOf(::GoalsViewModel)
viewModel { (id: GoalId) -> GoalDetailViewModel(get(), id) }
```

```kotlin
val vm = koinViewModel<GoalDetailViewModel> { parametersOf(goalId) }
```

A ViewModel that reads tenant data depends on a **session-scoped store** (`koinInject()` resolves
it from the current session scope) rather than holding its own copy; the store also owns the
commands ([`data-path.md`](data-path.md), [`session-scope.md`](session-scope.md)).

## Collecting

```kotlin
val state by viewModel.state.collectAsStateWithLifecycle()
```

`collectAsStateWithLifecycle` (lifecycle-runtime-compose) stops collecting when the host is not at
least STARTED; on web it behaves like `collectAsState`, on Android it saves work in background.

## Rules

- Always `koinViewModel<T>()` — never `remember { SomeViewModel() }`.
- ViewModels have no Compose imports and no platform objects.
- Guard no-op updates (`if (current.title == raw) return`) and double submissions
  (`if (state.value.busy) return`).
- Keep existing content visible while refreshing — `loading` over content is an inline indicator,
  not a full-screen spinner that wipes the list.
