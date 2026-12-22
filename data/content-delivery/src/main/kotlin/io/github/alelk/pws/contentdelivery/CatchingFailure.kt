package io.github.alelk.pws.contentdelivery

import kotlin.coroutines.cancellation.CancellationException

/**
 * The one place where `:data:content-delivery` catches exceptions (DR6, lock L6 `AdapterCatchingRatchetTest`).
 *
 * Runs [block]; an [Exception] becomes `Result.failure`, except [CancellationException], which is rethrown FIRST: a
 * cancelled download / import is not a failure — no `recordError`, no `DownloadState.Error`, no `Left` (DR27).
 * `Error`s (not `Exception`s) are not caught. `kotlin.runCatching` is not used here: it would catch both.
 *
 * A timeout of the caller's own making must not be a `withTimeout` inside the block (its `TimeoutCancellationException`
 * is a cancellation and would be rethrown): use `withTimeoutOrNull(...) ?: throw TimeoutException(...)` (see
 * `BookCatalogRepositoryImpl`, where a timed-out attempt is retried).
 */
@Suppress("TooGenericExceptionCaught") // the one place that turns an Exception into a Result
internal inline fun <T> catchingFailure(block: () -> T): Result<T> = try {
  Result.success(block())
} catch (e: CancellationException) {
  throw e
} catch (e: Exception) {
  Result.failure(e)
}
