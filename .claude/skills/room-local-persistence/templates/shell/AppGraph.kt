// di (commonMain, no Android): the app graph as a small state machine around the opening point.
package io.github.myorg.myapp.di

import arrow.core.Either
import arrow.core.left
import arrow.core.right
import io.github.myorg.myapp.data.db.AppDatabase
import io.github.myorg.myapp.data.db.DatabaseOpening
import io.github.myorg.myapp.domain.common.DatabaseOpenError
import io.github.myorg.myapp.domain.common.DiagnosticText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/** `Opening` (splash) -> `Ready(graph)` (normal UI) | `Failed(error)` (safe mode). */
sealed interface GraphState<out G> {
    data object Opening : GraphState<Nothing>

    data class Ready<G>(
        val graph: G,
    ) : GraphState<G>

    data class Failed(
        val error: DatabaseOpenError,
    ) : GraphState<Nothing>
}

/**
 * The app graph, opened OFF the main thread: database (version check, snapshot, migration,
 * identity check), then DI. [start] runs [open] once per process in the process-wide [scope]
 * (one `appScope` on `IO`); the activity shows a splash while [state] is [GraphState.Opening];
 * entry points without a screen (worker, widget, deep link) call [awaitReady] and do nothing when
 * it returns `null`.
 *
 * Automaton: `Opening -> Ready` (once; never changes again) or `Opening -> Failed`; from `Failed`,
 * [retry] ("Try again" in safe mode) goes back to `Opening` and runs the SAME [open] — so a file the
 * user replaced from outside, or a successful second attempt, resumes the normal UI without
 * recreating the activity or the process. Only one open runs at a time: [start] and [retry] during
 * `Opening` or after `Ready` do nothing. [G] is whatever the shell holds when ready (Koin, the
 * daily-task runner); it is opaque here, so the automaton is tested on the JVM with no database.
 */
class AppGraph<G : Any>(
    private val scope: CoroutineScope,
    private val open: suspend () -> Either<DatabaseOpenError, G>,
) {
    private val mutableState = MutableStateFlow<GraphState<G>>(GraphState.Opening)
    private val started = MutableStateFlow(false)

    val state: StateFlow<GraphState<G>> = mutableState.asStateFlow()

    /** The graph if already built; otherwise `null` (does not wait). */
    val readyOrNull: G?
        get() = (mutableState.value as? GraphState.Ready<G>)?.graph

    /** Begin opening (once per process): `Application.onCreate`. */
    fun start() {
        if (started.compareAndSet(expect = false, update = true)) launchOpen()
    }

    /** "Try again": only from [GraphState.Failed]; otherwise a no-op. */
    fun retry() {
        val current = mutableState.value
        if (current is GraphState.Failed && mutableState.compareAndSet(current, GraphState.Opening)) launchOpen()
    }

    /** Wait for the opening to end: the graph, or `null` when the database did not open (safe mode). */
    suspend fun awaitReady(): G? = (state.first { it !is GraphState.Opening } as? GraphState.Ready<G>)?.graph

    /**
     * An exception out of [open] is a programmer error (the graph did not assemble) — the splash must
     * not hang forever, so the state becomes [GraphState.Failed] (safe mode with a report) and the
     * exception continues to the scope's handler (diagnostics log).
     */
    @Suppress("TooGenericExceptionCaught")
    private fun launchOpen() {
        scope.launch {
            val opened =
                try {
                    open()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    mutableState.value =
                        GraphState.Failed(DatabaseOpenError.Unreadable(DiagnosticText(failure.describe())))
                    throw failure
                }
            mutableState.value = opened.fold(ifLeft = { GraphState.Failed(it) }, ifRight = { GraphState.Ready(it) })
        }
    }
}

private fun Exception.describe(): String = "${this::class.simpleName}: $message"

/** Factory outcome -> typed domain error. Lives in DI because the data module does not see the domain. */
internal fun DatabaseOpening<AppDatabase>.toEither(): Either<DatabaseOpenError, AppDatabase> =
    when (this) {
        is DatabaseOpening.Opened -> database.right()
        is DatabaseOpening.NewerVersion -> DatabaseOpenError.NewerVersion(fileVersion, supportedVersion).left()
        is DatabaseOpening.Unreadable -> {
            val restored = restoredFrom?.let { "; file restored from snapshot $it" }.orEmpty()
            DatabaseOpenError.Unreadable(DiagnosticText("${cause::class.simpleName}: ${cause.message}$restored")).left()
        }
    }

// Shell (Application.onCreate):
//   val graph = AppGraph(appScope) { openGraph() }      // openGraph: prepare ports -> DatabaseFactory.open(...)
//   graph.start()                                       //   .toEither().map { db -> startKoin { ... }; AppReady(...) }
// Activity: collect graph.state -> Opening: splash; Ready: normal NavDisplay; Failed: SafeModeScreen.
// JVM test (AppGraphTest): Opening->Ready once; Opening->Failed; retry only from Failed; exception -> Failed.
