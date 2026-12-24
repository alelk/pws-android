package io.github.alelk.pws.android.compose.telemetry

import io.github.alelk.pws.android.compose.architecture.scanFiles
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain

/** `Throwable.withoutMessages()` and its wiring into crash reports (plan 2026-12-23, step 17.3, DS11). */
class WithoutMessagesTest :
  FunSpec({

    test("the message is the class name, the stack is the same, suppressed errors are dropped") {
      val error = IllegalStateException("secret").apply { addSuppressed(RuntimeException("secret")) }

      val clean = error.withoutMessages()

      clean.message shouldBe "java.lang.IllegalStateException"
      clean.stackTrace.toList() shouldBe error.stackTrace.toList()
      clean.suppressed.toList().shouldBeEmpty()
      clean.cause shouldBe null
    }

    test("a chain of causes is kept up to 8 causes") {
      fun chain(causes: Int) = (1..causes).fold(RuntimeException("secret 0")) { cause, i ->
        RuntimeException("secret $i", cause)
      }

      chain(8).withoutMessages().withCauses() shouldHaveSize 9
      chain(20).withoutMessages().withCauses() shouldHaveSize 9
    }

    test("a cycle of causes ends") {
      val first = RuntimeException("secret")
      val second = IllegalStateException("secret", first)
      first.initCause(second)

      first.withoutMessages().withCauses() shouldHaveSize 9
    }

    test("of a message of SQLite only the result code is left") {
      mapOf(
        "FOREIGN KEY constraint failed (code 787 SQLITE_CONSTRAINT_FOREIGNKEY[787])" to
          "code 787 SQLITE_CONSTRAINT_FOREIGNKEY",
        "malformed MATCH expression: [(code 5 маяк] (code 1 SQLITE_ERROR): , while compiling: SELECT" to
          "code 1 SQLITE_ERROR",
        "UNIQUE constraint failed: tags.name (code 2067)" to "code 2067",
        "Error code: 19, message: маяк" to "code 19",
      ).forEach { (message, code) ->
        FakeSQLiteException(message).withoutMessages().message shouldBe "${FakeSQLiteException::class.java.name}: $code"
      }
      // A subclass is recognised by its parent; a message without a code leaves nothing.
      object : FakeSQLiteException("маяк") {}.withoutMessages().message.shouldNotBeNull() shouldNotContain "маяк"
    }

    test("a code in the message of another error is not copied") {
      IllegalStateException("song (code 42)").withoutMessages().message shouldBe "java.lang.IllegalStateException"
    }

    // A scan: the builder of the SDK calls Android, so the config cannot be built on a plain JVM.
    test("a crash goes through the same function: the SDK is activated with it as the crash transformer") {
      val shell = scanFiles("app-compose/src/main").single { it.relativePath.endsWith("/AppMetricaTelemetry.kt") }

      shell.code shouldContain ".withCrashTransformer { it.withoutMessages() }"
    }
  })

private open class FakeSQLiteException(message: String) : RuntimeException(message)

private fun Throwable.withCauses(): List<Throwable> = generateSequence(this) { it.cause }.take(100).toList()
