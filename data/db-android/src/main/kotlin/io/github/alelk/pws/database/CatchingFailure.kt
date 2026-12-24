package io.github.alelk.pws.database

import kotlin.coroutines.cancellation.CancellationException

/**
 * The module's one catching helper. Runs [block]; an [Exception] becomes `Result.failure`, except [CancellationException], which is
 * rethrown FIRST: a cancelled migration is not a failed one. `Error`s are not caught.
 */
@Suppress("TooGenericExceptionCaught") // the one place that turns an Exception into a Result
internal inline fun <T> catchingFailure(block: () -> T): Result<T> = try {
  Result.success(block())
} catch (e: CancellationException) {
  throw e
} catch (e: Exception) {
  Result.failure(e)
}
