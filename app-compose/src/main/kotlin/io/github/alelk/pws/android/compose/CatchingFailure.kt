package io.github.alelk.pws.android.compose

import kotlin.coroutines.cancellation.CancellationException

/**
 * The one helper of `:app-compose` for the shell's port calls (backup export/import, bundle import) — lock L6
 * `AdapterCatchingRatchetTest`, DR6.
 *
 * Runs [block]; an [Exception] becomes `Result.failure`, except [CancellationException], which is rethrown FIRST: a
 * cancelled operation is not a failure — no error toast, no `recordError` (DR27). `Error`s are not caught.
 * `kotlin.runCatching` is not used for suspend calls here: it would catch both.
 */
@Suppress("TooGenericExceptionCaught") // the one place that turns an Exception into a Result
internal inline fun <T> catchingFailure(block: () -> T): Result<T> = try {
  Result.success(block())
} catch (e: CancellationException) {
  throw e
} catch (e: Exception) {
  Result.failure(e)
}
