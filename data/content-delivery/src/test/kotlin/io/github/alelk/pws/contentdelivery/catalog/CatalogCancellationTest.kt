package io.github.alelk.pws.contentdelivery.catalog

import arrow.core.Either
import io.github.alelk.pws.domain.core.error.DomainError
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicReference

/**
 * Step 11.2 (DR6, DR27; no Robolectric — runs on the plain JVM): a catalog fetch that is cancelled (the screen is left)
 * never returns a `Left(UnknownError)` — the cancellation is rethrown by the module helper `catchingFailure` (it used
 * to be caught by `runCatching`: with `maxAttempts = 1` the call returned `Left`; with more attempts the next `delay`
 * rethrew it).
 * Pair: a real failure is still `Left`.
 */
class CatalogCancellationTest :
  FunSpec({
    val catalogUrl = "https://example.test/catalog/index.json"

    test("a cancelled fetch does not return a value") {
      runBlocking {
        val inRequest = CompletableDeferred<Unit>()
        val engine = MockEngine {
          inRequest.complete(Unit)
          awaitCancellation()
        }
        val repo = BookCatalogRepositoryImpl(
          catalogUrl,
          bundleVariant = "ru",
          httpClient = HttpClient(engine),
          maxAttempts = 1,
        )
        val returned = AtomicReference<Either<*, *>?>(null)
        val job = launch { returned.set(repo.getAvailableBooks()) }
        withTimeout(10_000) { inRequest.await() }
        job.cancel()
        job.join()
        returned.get().shouldBeNull()
      }
    }

    test("pair: a failed fetch is still a Left after all attempts") {
      runBlocking {
        val repo = BookCatalogRepositoryImpl(
          catalogUrl,
          bundleVariant = "ru",
          httpClient = HttpClient(MockEngine { respondError(HttpStatusCode.InternalServerError) }),
          maxAttempts = 1,
        )
        repo.getAvailableBooks().isLeft() shouldBe true
        repo.getAvailableBooks().leftOrNull().shouldBeInstanceOf<DomainError.Infrastructure>()
      }
    }
  })
