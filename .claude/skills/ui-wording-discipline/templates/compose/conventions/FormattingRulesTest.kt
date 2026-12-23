package io.github.myorg.myapp.features.conventions

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import java.io.File

/**
 * One format for dates, times, durations and signed amounts (`ui-words.md` §Formats).
 *
 * Hand-built formats drift one file at a time — «24.09» next to «24 Sep», «0:12:00» as a status,
 * «-0» with a hyphen — each written by following the nearest example. The forms live in
 * `designsystem/DateFormat.kt` (pure shape functions + locale-aware wrappers) and
 * `amounts/AmountWording.kt` (`formatSignedAmount`); this test makes a new hand-built format a build
 * failure instead of a review finding.
 *
 * Each rule allows only the files that *are* the format, each with its reason. [KNOWN_VIOLATIONS]
 * (file → rule id) is compared with the facts **by exact equality**. It only shrinks.
 */
class FormattingRulesTest :
    FunSpec({
        val root = File(FORMAT_SOURCE_ROOT)
        val files = root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

        // Vacuity guard: a wrong working directory or a moved formatter would empty every rule.
        test("UI sources are found and the formatter exists") {
            files.size shouldBeGreaterThan MIN_EXPECTED_FILES
            files.any { it.formatPath() == DATE_FORMATTER } shouldBe true
        }

        FORMAT_RULES.forEach { rule ->
            test(rule.name) {
                val found = rule.violations(files).filterNot { (it.file to rule.id) in KNOWN_VIOLATIONS }
                withClue(found.joinToString("\n")) { found.size shouldBe 0 }
            }
        }

        test("KNOWN_VIOLATIONS is exactly the set of files that break a rule") {
            val actual = FORMAT_RULES.flatMap { rule -> rule.violations(files).map { it.file to rule.id } }.toSet()
            actual shouldBe KNOWN_VIOLATIONS
        }
    })

/** Hand-built formats not yet moved to the formatter, as (file, rule id). Only shrinks. */
private val KNOWN_VIOLATIONS: Set<Pair<String, String>> = emptySet()

private const val FORMAT_SOURCE_ROOT = "src/commonMain/kotlin/io/github/myorg/myapp/features"
private const val MIN_EXPECTED_FILES = 50
private const val DATE_FORMATTER = "designsystem/DateFormat.kt"

/** The files that are the format — each with the reason it may do what the rest may not. */
private val FORMAT_FILES =
    mapOf(
        DATE_FORMATTER to "the one home of every date, time, duration and zone form",
        "designsystem/TimeInput.kt" to "an «HH:MM» input field: typing needs two fixed digits; not a display form",
    )

/** A sign glued to a number is written only where the signed forms live. */
private val SIGN_FILES =
    mapOf(
        "amounts/AmountWording.kt" to "formatSignedAmount, the one home of the sign (U+2212 minus)",
        DATE_FORMATTER to "the sign of a UTC offset in «Moscow (UTC+3)»",
    )

private data class FormatViolation(
    val file: String,
    val line: Int,
    val fragment: String,
) {
    override fun toString(): String = "$file:$line: $fragment"
}

private class FormattingRule(
    val id: String,
    val name: String,
    private val pattern: Regex,
    private val allowed: Map<String, String>,
) {
    fun violations(files: List<File>): List<FormatViolation> =
        files
            .filterNot { it.formatPath() in allowed }
            .flatMap { file ->
                file.readLines().flatMapIndexed { index, text ->
                    pattern.findAll(text).map { FormatViolation(file.formatPath(), index + 1, it.value) }.toList()
                }
            }
}

private val FORMAT_RULES =
    listOf(
        FormattingRule(
            "pad",
            "pad — no `padStart(2, '0')`: hours, minutes and seconds are the formatter's",
            Regex("""padStart\(2, '0'\)"""),
            FORMAT_FILES,
        ),
        FormattingRule(
            "digits",
            "digits — no «24.09» from `dayOfMonth` / `monthNumber`: a day is the formatter's",
            Regex("""\.(dayOfMonth|day)\}\.|monthNumber\.toString\(\)"""),
            FORMAT_FILES,
        ),
        FormattingRule(
            "sign",
            "sign — no «\"+\$n\"» / «\"-\$n\"» / «\"−\$n\"»: a signed amount is formatSignedAmount",
            Regex(""""[+\-−]\$"""),
            SIGN_FILES,
        ),
    )

/** The path relative to the UI source root — the unit of every list above. */
private fun File.formatPath(): String = invariantSeparatorsPath.substringAfter("$FORMAT_SOURCE_ROOT/")
