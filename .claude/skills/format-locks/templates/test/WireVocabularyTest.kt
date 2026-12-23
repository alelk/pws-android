package io.github.myorg.myapp.server.transport

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.io.File

/*
 * TEMPLATE (evidence: family-planner step 76 A6, WireVocabularyTest + wire-vocabulary.txt, 38 -> 51 lines).
 * Lives in server:transport, which sees api:mapping sources and the domain classes on one classpath.
 *
 * The values of an enum on the wire are data. Mapping writes `.name` and reads `valueOf`, so ONE renamed constant
 * changes the wire, the column and its CHECK at once, and every round-trip test stays green because both ends moved.
 * `wire-vocabulary.txt` pins every domain enum the mapping layer touches, values in declaration order.
 * A change to it is a decision, made by editing the file (the failure prints the text to paste).
 */
class WireVocabularyTest :
    FunSpec({
        test("the enums the mapping layer puts on the wire are wire-vocabulary.txt") {
            val live = liveVocabulary()
            (live.size > 3) shouldBe true // floor guard: a moved directory is not a pass. Raise as the file grows.
            withClue("Actual (paste into wire-vocabulary.txt if the change is intended):\n${live.joinToString("\n")}") {
                live shouldBe expectedVocabulary()
            }
        }
    })

private val MAPPING_SOURCES = File("../../api/mapping/src/commonMain/kotlin")

private val DOMAIN_IMPORT = Regex("""(?m)^import (io\.github\.myorg\.myapp\.domain\.[\w.]+)$""")

/** `Enum: A, B, C` for every domain enum imported by `api:mapping`, sorted by name. */
private fun liveVocabulary(): List<String> =
    MAPPING_SOURCES
        .walkTopDown()
        .filter { it.isFile && it.extension == "kt" }
        .flatMap { file -> DOMAIN_IMPORT.findAll(file.readText()).map { it.groupValues[1] } }
        .toSet()
        .mapNotNull(::enumClassOrNull)
        .map { type -> "${type.name.substringAfterLast('.').replace('$', '.')}: ${type.enumConstants.joinToString(", ")}" }
        .sorted()

/** The class an import names when it is an enum - a nested one is `Outer$Inner` to the JVM. */
private fun enumClassOrNull(fqcn: String): Class<*>? {
    val parts = fqcn.split('.')
    for (split in parts.indices.reversed()) {
        val name = parts.take(split + 1).joinToString(".") + parts.drop(split + 1).joinToString("") { "$$it" }
        val type = runCatching { Class.forName(name) }.getOrNull() ?: continue
        return type.takeIf { it.isEnum }
    }
    return null
}

private fun expectedVocabulary(): List<String> =
    checkNotNull(WireVocabularyTest::class.java.getResourceAsStream("/wire-vocabulary.txt"))
        .bufferedReader()
        .readLines()
        .filter { it.isNotBlank() && !it.startsWith("#") }
