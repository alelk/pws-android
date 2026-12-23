package io.github.myorg.myapp.features.common

import io.github.myorg.myapp.client.ApiError

/** Where a screen's requests stand. One name per concept across the module (`busy`, never `saving`). */
data class Request(
    /** What the screen was opened for is being read. Drawn as a loader. */
    val loading: Boolean = false,
    /** An action a person started is running. Drawn as a disabled button, not as a loader. */
    val busy: Boolean = false,
    val error: ApiError? = null,
)

/**
 * A state that carries a [Request]. A state declares two lines — `request` and `withRequest` (a `copy`) —
 * and [FeatureViewModel] raises and lowers the flags. No `UiState<T>` wrapper: screen states differ, and
 * this is all they share.
 */
interface Async<S : Async<S>> {
    val request: Request

    fun withRequest(request: Request): S

    val loading: Boolean get() = request.loading

    val busy: Boolean get() = request.busy

    val error: ApiError? get() = request.error
}

/** Which flag is up while a request runs; [None] for a write the screen does not wait for. */
enum class Flag { Loading, Busy, None }

fun <S : Async<S>> S.raised(flag: Flag): S = flagged(flag, true)

fun <S : Async<S>> S.lowered(flag: Flag): S = flagged(flag, false)

fun <S : Async<S>> S.withError(error: ApiError?): S = withRequest(request.copy(error = error))

private fun <S : Async<S>> S.flagged(
    flag: Flag,
    up: Boolean,
): S =
    when (flag) {
        Flag.Loading -> withRequest(request.copy(loading = up))
        Flag.Busy -> withRequest(request.copy(busy = up))
        Flag.None -> this
    }
