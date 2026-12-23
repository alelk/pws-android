package io.github.alelk.pws.android.compose.telemetry

import io.github.alelk.pws.android.compose.architecture.REPO_ROOT
import io.github.alelk.pws.android.compose.architecture.scanFiles
import io.github.alelk.pws.domain.core.Locale
import io.github.alelk.pws.domain.core.Version
import io.github.alelk.pws.domain.core.ids.BookId
import io.github.alelk.pws.portable.BackupService
import io.github.alelk.pws.portable.model.Backup
import io.github.alelk.pws.portable.model.Song
import io.github.alelk.pws.portable.model.SongNumber
import io.kotest.assertions.assertSoftly
import io.kotest.assertions.throwables.shouldThrowAny
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import java.io.File

/**
 * Lock L5 of plan 2026-12-23 (step 17, DS11): the message of an exception never leaves the phone. The message of any
 * library may quote the user's data — kaml quotes the line it could not parse, i.e. the text of a song.
 *
 * A beacon word is planted in every place a [Throwable] can carry text, and everything handed to the SDK is searched
 * for it. Floor: the class and the stack must still be there — an empty report would hide the beacon just as well.
 *
 * `xtest … PENDING(17.3)` wait for `Throwable.withoutMessages()`; the expectations must not be edited then.
 */
class TelemetryCarriesNoMessageTest :
  FunSpec({

    val inMessage = IllegalStateException("cannot save $BEACON")
    val rootCause = UnsupportedOperationException(BEACON)
    val inCause = IllegalStateException("outer", IllegalArgumentException("middle", rootCause))
    val inSuppressed = IllegalStateException("outer").apply { addSuppressed(IllegalArgumentException(BEACON)) }

    test("floor: the class of the error and of its causes and a stack are in the report") {
      assertSoftly {
        listOf(inMessage, inCause, inSuppressed, parserError()).forEach { error ->
          val sent = send(error)
          withClue("${error::class.simpleName}: ${sent.text}") {
            generateSequence<Throwable>(error) { it.cause }.forEach { sent.text shouldContain it::class.simpleName!! }
            sent.throwable.stackTrace.toList().shouldNotBeEmpty()
            sent.throwable.stackTrace.first().toString() shouldContain error.stackTrace.first().methodName
          }
        }
      }
    }

    test("floor: the real parser does quote the user's text") {
      parserError().stackTraceToString() shouldContain BEACON
    }

    // PENDING(17.3)
    xtest("the message of an error is not sent [PENDING(17.3)]") {
      send(inMessage).text shouldNotContain BEACON
    }

    // PENDING(17.3)
    xtest("the message of a cause is not sent [PENDING(17.3)]") {
      send(inCause).text shouldNotContain BEACON
    }

    // PENDING(17.3)
    xtest("the message of a suppressed error is not sent [PENDING(17.3)]") {
      send(inSuppressed).text shouldNotContain BEACON
    }

    // PENDING(17.3)
    xtest("the error of the backup parser does not carry the song text out [PENDING(17.3)]") {
      send(parserError()).text shouldNotContain BEACON
    }

    test("scan: the label of recordError is always a plain string literal (floor: 15 places)") {
      val dirs = mainSourceSets()
      val calls = scanFiles(*dirs.toTypedArray()).flatMap { file ->
        file.code.recordErrorCalls().map { file.relativePath to it }
      }
      println("L5 android: sourceSets=$dirs recordError calls=${calls.size}")

      calls.size shouldBeGreaterThanOrEqual MIN_CALLS
      calls.filterNot { (_, arguments) -> arguments.haveLiteralLabel() }.shouldBeEmpty()
    }

    test("scan guard: the pattern sees a computed, a templated, a missing and a hidden label") {
      val good = """
        t.recordError(e, "ok", mapOf(A to "a, b"))
        t.recordError(IllegalStateException("x (, ", e), message = "ok_too")
        override fun recordError(throwable: Throwable, message: String?) = Unit
      """
      val bad = """
        t.recordError(e, e.message)
        t.recordError(e, "failed_${'$'}id")
        t.recordError(e)
        runCatching { }.onFailure(t::recordError)
      """
      good.recordErrorCalls().map { it.haveLiteralLabel() } shouldContainExactly listOf(true, true)
      bad.recordErrorCalls().map { it.haveLiteralLabel() } shouldContainExactly listOf(false, false, false, false)
    }
  })

private const val BEACON = "маяк"
private const val MIN_CALLS = 15

private class Sent(val throwable: Throwable, labels: List<String?>) {
  /** Everything the SDK can read as text: labels, error environment, the error, its causes and suppressed ones. */
  val text = (labels + throwable.stackTraceToString()).joinToString("\n")
}

/** What reaches the SDK when the shell records [error]. */
private fun send(error: Throwable): Sent {
  val sent = mutableListOf<Sent>()
  val environment = mutableListOf<String?>()
  AppMetricaTelemetry(
    sendError = { groupId, message, throwable -> sent += Sent(throwable, listOf(groupId, message) + environment) },
    putErrorEnvironment = { key, value -> environment += "$key=$value" },
  ).recordError(error, "backup_import_failed")
  return sent.single()
}

/** The error of a manual import of a file that was cut off in the middle of the song text the user has edited. */
private fun parserError(): Throwable {
  val song = Song(
    number = SongNumber(BookId.parse("Book-1"), 2),
    version = Version(1, 0),
    locale = Locale.RU,
    name = "Mine",
    lyric = "$BEACON of my own words, cut here",
  )
  val yaml = BackupService().writeAsString(Backup(songs = listOf(song)))
  return shouldThrowAny { BackupService().readFromString(yaml.substringBefore(", cut here")) }
}

/** Every non-test source set of the app and of the `:data:*` modules, relative to the repository root. */
private fun mainSourceSets(): List<String> {
  val dataModules = File(REPO_ROOT, "data").listFiles().orEmpty().filter { File(it, "src").isDirectory }
  val modules = listOf("app-compose") + dataModules.map { "data/${it.name}" }
  return modules.sorted().flatMap { module ->
    File(REPO_ROOT, "$module/src").listFiles().orEmpty()
      .filter { it.isDirectory && !it.name.startsWith("test") && !it.name.startsWith("androidTest") }
      .map { "$module/src/${it.name}" }
      .sorted()
  }
}

/** The second argument (positional or named) is a literal without a template. */
private fun List<String>.haveLiteralLabel(): Boolean = getOrNull(1).orEmpty().matches(LITERAL_LABEL)

/** The arguments of every `recordError` call; a function reference has none, a declaration is skipped. */
private fun String.recordErrorCalls(): List<List<String>> = RECORD_ERROR.findAll(this)
  .filter { it.groupValues[1].isEmpty() }
  .map { if (it.groupValues[2].isEmpty()) emptyList() else argumentsFrom(it.range.last + 1) }
  .toList()

/** Splits the argument list that starts at [start] by its top-level commas; string literals are skipped as a whole. */
private fun String.argumentsFrom(start: Int): List<String> {
  val arguments = mutableListOf("")
  var depth = 0
  for (token in ARGUMENT_TOKEN.findAll(this, start).map { it.value }) {
    when {
      depth == 0 && token == ")" -> break
      depth == 0 && token == "," -> arguments += ""
      else -> {
        if (token in OPENING) depth++
        if (token in CLOSING) depth--
        arguments[arguments.lastIndex] += token
      }
    }
  }
  return arguments.map { it.trim() }.filter { it.isNotEmpty() }
}

private val LITERAL_LABEL = Regex("""(message\s*=\s*)?"[^"$]+"""")
private val RECORD_ERROR = Regex("""(fun\s+)?\brecordError\b(\()?""")
private val ARGUMENT_TOKEN = Regex(""""(?:\\.|[^"\\])*"|[\s\S]""")
private val OPENING = setOf("(", "{", "[")
private val CLOSING = setOf(")", "}", "]")
