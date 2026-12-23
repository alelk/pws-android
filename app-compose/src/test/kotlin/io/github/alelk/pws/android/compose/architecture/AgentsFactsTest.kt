package io.github.alelk.pws.android.compose.architecture

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import java.io.File

/**
 * Rule: what the agent documents state about this repository is true where a machine can check it (plan 2026-12-23,
 * step 18.3) — the flavor table of `AGENTS.md` and every `.kt` / `.sh` / `.md` file named in [DOCUMENTS].
 * Why: agents act on these documents; they listed packages the app never had under these flavors and files that had
 * been deleted.
 *
 * A file is named either by its name or by the end of its path (`security/KeyManager.kt`). Paths into `pws-core` and
 * globs are not looked at. The documents are inputs of the unit test tasks (`app-compose/build.gradle.kts`).
 *
 * See it red: put `io.github.alelk.pws.app.compose` back into the `ru` row of the table, or name `markBuiltInBooks.kt`
 * in `AGENTS.md`, and run `./gradlew :app-compose:testRuDebugUnitTest`, then revert.
 */
class AgentsFactsTest :
  FunSpec({
    test("the flavor table of AGENTS.md is applicationId + applicationIdSuffix of app-compose/build.gradle.kts") {
      documentedPackages() shouldBe builtPackages()
    }

    test("every file named in the agent documents exists") {
      val mentions = DOCUMENTS.flatMap { document -> mentionedFiles(document).map { document to it } }
      withClue("the scan found too few mentions and would pass vacuously") { mentions.size shouldBeGreaterThanOrEqual MENTIONS_FLOOR }

      val files = repositoryFiles()
      val missing = mentions.filter { (_, name) -> files.none { it == name || it.endsWith("/$name") } }
      withClue("Not found (document to name):\n${missing.joinToString("\n")}") {
        // exact equality: an exception nobody needs any more is red too
        missing.map { it.second }.toSet() shouldBe NOT_IN_THE_REPOSITORY.keys
      }
    }
  })

private val DOCUMENTS = listOf("AGENTS.md", "CLAUDE.md", "docs/MODULES.md")

private const val MENTIONS_FLOOR = 60

/** Named file -> why it is not looked for in this repository. */
private val NOT_IN_THE_REPOSITORY: Map<String, String> =
  mapOf(
    "PwsSchema.kt" to "pws-core, :data:db-room",
    "DbTypeConverters.kt" to "pws-core, :data:db-room",
    "SKILL.md" to "the entry file of every skill; skill folders are not indexed, their templates are not repository code",
  )

private val AGENT_COPIES = listOf(".claude/", ".junie/")

private fun read(path: String) = ScannedFile(path, File(REPO_ROOT, path).readText())

private fun repositoryFiles(): List<String> = scanFiles(".", extensions = setOf("kt", "sh", "md"))
  .map { it.relativePath.removePrefix("./") }
  .filterNot { path -> AGENT_COPIES.any { path.startsWith(it) } }

/** A run of path characters that ends in `.kt`, `.sh` or `.md`; `build.gradle.kts` is not one. */
private val FILE_MENTION = Regex("""[\w.\-/{}<>*]+\.(?:kt|sh|md)(?!\w)""")

/** A path with a placeholder (`src/{ru,uk}/.../X.kt`) is looked up by the file name, a glob (`*.kt`) not at all. */
private fun mentionedFiles(document: String): List<String> = FILE_MENTION.findAll(read(document).text)
  .map { it.value.removePrefix("./") }
  .filterNot { "pws-core/" in it }
  .map { if ("..." in it || it.any { char -> char in "{}<>*" }) it.substringAfterLast('/') else it }
  .filterNot { '*' in it || it.substringBeforeLast('.').let { stem -> stem.isEmpty() || stem.endsWith('/') } }
  .toList()

/** Flavor -> package, from the table of section 3. */
private fun documentedPackages(): Map<String, String> {
  val section = read("AGENTS.md").text.substringAfter("## 3. Flavors").substringBefore("\n## ")
  return Regex("""^\|\s*`(\w+)`\s*\|.*?`((?:\w+\.)+\w+)`""", RegexOption.MULTILINE)
    .findAll(section)
    .associate { it.groupValues[1] to it.groupValues[2] }
}

/** Flavor -> package, as the build makes it. */
private fun builtPackages(): Map<String, String> {
  val build = read("app-compose/build.gradle.kts").code
  val base = requireNotNull(literal("applicationId", build.block("defaultConfig"))) { "no applicationId in defaultConfig" }
  val flavors = build.block("productFlavors")
  return Regex("""create\("(\w+)"\)""").findAll(flavors).map { it.groupValues[1] }.associateWith { flavor ->
    val body = flavors.block("""create("$flavor")""")
    val ownId = literal("applicationId", body) ?: rustoreId().takeIf { "RustoreInvariants.APPLICATION_ID" in body }
    require(ownId != null || "applicationId =" !in body) { "flavor $flavor: unknown form of applicationId" }
    (ownId ?: base) + literal("applicationIdSuffix", body).orEmpty()
  }
}

private fun literal(property: String, code: String): String? = Regex("""\b$property\s*=\s*"([^"]*)"""").find(code)?.groupValues?.get(1)

private fun rustoreId(): String = requireNotNull(
  literal("APPLICATION_ID", read("convention-plugins/src/main/kotlin/io/github/alelk/pws/build/VerifyRustoreInvariantsTask.kt").code),
) { "RustoreInvariants.APPLICATION_ID not found" }

/** What stands between the braces after [header]. */
private fun String.block(header: String): String {
  val start = indexOf("$header {")
  require(start >= 0) { "no block $header" }
  val open = start + header.length + 1
  var depth = 0
  for (i in open until length) {
    when (this[i]) {
      '{' -> depth++
      '}' -> if (--depth == 0) return substring(open + 1, i)
    }
  }
  error("block $header is not closed")
}
