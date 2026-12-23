package io.github.myorg.myapp.features.conventions

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.io.File

/*
 * TEMPLATE (evidence: step 76 A1). A screen never branches on `ApiErrorInfo.message`: that text is for the logs, and a
 * server phrase edited for a log line must not silently change what a user sees. A screen that must tell one refusal
 * from another reads `info.reason` (= details["reason"]) next to `info.code`. The known-readers set is EMPTY and
 * compared by exact equality - a reader is a decision with a reason (turn the Set into a Map<file, reason> if one stays).
 */
class ErrorReasonTest :
    FunSpec({
        val root = File("src/commonMain/kotlin")
        val sources = root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

        test("the screens are where this test looks for them") {
            (sources.size > 50) shouldBe true
        }

        test("no screen reads info.message") {
            val readers =
                sources
                    .filter { MESSAGE_READ.containsMatchIn(it.readText()) }
                    .map { it.relativeTo(root).invariantSeparatorsPath }
                    .toSet()
            withClue("info.message readers: $readers") { readers shouldBe KNOWN_MESSAGE_READERS }
        }
    })

private val MESSAGE_READ = Regex("""\binfo\.message\b""")

private val KNOWN_MESSAGE_READERS: Set<String> = emptySet()
