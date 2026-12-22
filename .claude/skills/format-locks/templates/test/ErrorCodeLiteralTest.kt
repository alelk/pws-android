package io.github.myorg.myapp.server.transport

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import java.io.File

/*
 * TEMPLATE (evidence: step 76 A2). An error code on the wire is a constant of `ApiErrorCodes` (api:contract), read by
 * the server and the client alike - never a string literal in the transport. No exceptions list: the rule is cheap.
 */
class ErrorCodeLiteralTest :
    FunSpec({
        val root = File("src/main/kotlin")
        val sources = root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

        test("the transport sources are where this test looks for them") {
            (sources.size > 20) shouldBe true
            sources.any { "ApiErrorCodes." in it.readText() } shouldBe true
        }

        test("no ApiErrorDto is built with a literal code") {
            val offenders =
                sources
                    .filter { LITERAL_CODE.containsMatchIn(it.readText()) }
                    .map { it.relativeTo(root).invariantSeparatorsPath }
            withClue("literal error codes in: $offenders") { offenders.shouldBeEmpty() }
        }
    })

/** `ApiErrorDto(` followed, across whitespace and line breaks, by a string literal. */
private val LITERAL_CODE = Regex("ApiErrorDto\\(\\s*\"")
