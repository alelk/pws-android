package io.github.myorg.myapp.features.common

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import arrow.core.Either
import io.github.myorg.myapp.client.ApiError
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The one "raise flag → call → fold Either → lower flag" block. Written by hand per call it has one
 * recurring bug: the failure branch forgets to lower the flag and the screen spins forever even
 * though the error arrived. A source rule keeps `loading = true` / `busy = true` out of screens.
 */
abstract class FeatureViewModel<S : Async<S>> : ViewModel() {
    protected abstract val mutableState: MutableStateFlow<S>

    /**
     * Raises [flag] **before it returns** (a second press sees it), runs [call] and lowers the flag on
     * both outcomes.
     *
     * - [record] says where a refusal is written (`null` on success): [Request.error], unless the screen
     *   keeps an action's refusal apart from a load's.
     * - [onSuccess] folds the value into the state and is pure; whatever calls out or starts another
     *   request goes into [then], which runs after the state is written.
     *
     * Returns the [Job] so a caller can cancel an earlier attempt (search as you type).
     */
    protected fun <T> launchRequest(
        call: suspend () -> Either<ApiError, T>,
        flag: Flag = Flag.Loading,
        record: (S, ApiError?) -> S = { s, error -> s.withError(error) },
        then: (T) -> Unit = {},
        onSuccess: (S, T) -> S = { s, _ -> s },
    ): Job {
        mutableState.update { it.raised(flag) }
        return viewModelScope.launch {
            call().fold(
                { error -> mutableState.update { record(it.lowered(flag), error) } },
                { value ->
                    mutableState.update { onSuccess(record(it.lowered(flag), null), value) }
                    then(value)
                },
            )
        }
    }
}
