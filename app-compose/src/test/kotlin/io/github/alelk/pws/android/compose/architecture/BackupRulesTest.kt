package io.github.alelk.pws.android.compose.architecture

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Rule (plan 2026-12-23, step 20.6): what the system takes to another phone is decided per file, in the table "Files of the app" of
 * `docs/data-security.md`. The rules of both XML files are that table, and a storage name of the code has a row in it.
 * Why: a file encrypted with a key of this phone only does harm on another one, and a copy of the user's data excluded by mistake
 * does not reach it. Nothing else fails on either.
 *
 * See it red: delete a line of `res/xml/backup_rules.xml` and run `./gradlew :app-compose:testRuDebugUnitTest`, then revert.
 */
class BackupRulesTest :
  FunSpec({
    val rows = tableRows()
    val excluded = rows.filter { it.carried == "excluded" }.map { "${it.domain}:${it.path}" }.sorted()

    test("the table is read, one row per file") {
      excluded.size shouldBeGreaterThanOrEqual 15
      rows.map { "${it.domain}:${it.path}" }.let { it shouldBe it.distinct() }
      rows.map { it.carried }.distinct().filterNot { it in setOf("yes", "excluded", "with its directory", "never") }.shouldBeEmpty()
    }

    test("an encrypted database of an older version opens on this phone only, so it is excluded with its side files") {
      val files = listOf("pws.3.2.3.db", "pws.3.3.0.db").flatMap { name -> listOf("", "-journal", "-wal", "-shm").map { "database:$name$it" } }
      excluded shouldContainAll files
    }

    test("Android takes a path of a rule literally, so an excluded one has no wildcard") {
      excluded.filter { "*" in it }.shouldBeEmpty()
    }

    test("backup_rules.xml excludes what the table excludes") {
      val root = xml("backup_rules")
      root.tagName shouldBe "full-backup-content"
      excludes(root) shouldBe excluded
    }

    listOf("cloud-backup", "device-transfer").forEach { section ->
      test("data_extraction_rules.xml, $section, excludes what the table excludes") {
        val root = xml("data_extraction_rules")
        root.tagName shouldBe "data-extraction-rules"
        root.elements().map { it.tagName } shouldBe listOf("cloud-backup", "device-transfer")
        excludes(root.elements().single { it.tagName == section }) shouldBe excluded
      }
    }

    test("every storage name of the code has a row in the table") {
      val names = storageNames(scanFiles("app-compose/src", "data").filter { it.isProduction() })
      names.map { it.name } shouldContainAll
        listOf("pws.db", "pws.2.3.0.db", "unopened", "legacy-migrated", "user_data_safety_copy.yaml", "pws_seed_books.xml") +
        listOf("pws_db_security.xml", "pws_database_open.xml", "datastore/app-settings.preferences_pb")
      val unknown = names.filterNot { name -> rows.any { it.covers(name) } }
      withClue("No row of docs/data-security.md for:\n${unknown.joinToString("\n")}") { unknown.shouldBeEmpty() }
    }
  })

private class Row(val domain: String, val path: String, val carried: String) {
  private val pattern = Regex(path.split('*').joinToString("[^/]*") { Regex.escape(it) })
  private val lastSegment = Regex(path.substringAfterLast('/').split('*').joinToString("[^/]*") { Regex.escape(it) })

  /** A name with a known domain needs the whole path; a name of a file in some directory, its end. */
  fun covers(name: StorageName): Boolean = when (name.domain) {
    null -> pattern.matches(name.name) || lastSegment.matches(name.name)
    else -> domain == name.domain && pattern.matches(name.name)
  }
}

private data class StorageName(val name: String, val domain: String?, val file: String)

/** One [Row] for each name in the path cell of each line of the table. */
private fun tableRows(): List<Row> = File(REPO_ROOT, "docs/data-security.md").readText()
  .substringAfter("\n## Files of the app")
  .substringBefore("\n## ")
  .lines()
  .filter { it.startsWith("| ") && "`" in it }
  .flatMap { line ->
    val cells = line.trim('|').split('|').map { it.trim() }
    val (domain, paths) = cells
    Regex("`([^`]+)`").findAll(paths).map { Row(domain, it.groupValues[1], cells.last().substringBefore(':')) }.toList()
  }

private fun xml(name: String): Element = DocumentBuilderFactory.newInstance().newDocumentBuilder()
  .parse(File(REPO_ROOT, "app-compose/src/main/res/xml/$name.xml")).documentElement

private fun Element.elements(): List<Element> = (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }

/** An `include` or another attribute would change what the whole section means, so there is none. */
private fun excludes(section: Element): List<String> = section.elements().map { rule ->
  rule.tagName shouldBe "exclude"
  rule.attributes.length shouldBe 2
  "${rule.getAttribute("domain")}:${rule.getAttribute("path")}"
}.sorted()

/** A literal or a constant; anything else is a name derived from another one. */
private const val NAME = """("[^"\n]*"|(?:\w+\.)*[A-Z][A-Z_0-9]*\b)"""
private val PREFERENCES = Regex("""\bgetSharedPreferences\(\s*([^,]+?)\s*,""")
private val DATA_STORE = Regex("""\bpreferencesDataStore\(\s*name\s*=\s*([^,)]+?)\s*[,)]""")
private val FILE_IN_DIRECTORY = Regex("""\bFile\([^,()\n]+,\s*$NAME""")
private val FILE_LITERAL = Regex(""""([^"\\\n]*\.(?:db|yaml|xml|dat|json|preferences_pb))"""")

/**
 * The names under which the code stores something: of `SharedPreferences`, of a DataStore, of a file made in a directory, and every
 * literal that looks like a file. A part put in at run time stands as `1`; a name that begins with one is derived and is left out.
 */
private fun storageNames(files: List<ScannedFile>): List<StorageName> {
  fun valueOf(argument: String, file: ScannedFile): String? {
    if (argument.startsWith('"')) return argument.removeSurrounding("\"")
    val qualifier = argument.substringBeforeLast('.', "")
    val declaring = if (qualifier.isEmpty()) listOf(file) else files.filter { Regex("""\b(class|object) $qualifier\b""") in it.code }
    val constant = Regex("""const val ${argument.substringAfterLast('.')}\s*=\s*"([^"]*)"""")
    return declaring.firstNotNullOfOrNull { constant.find(it.code)?.groupValues?.get(1) }
  }

  return files.flatMap { file ->
    fun found(regex: Regex) = regex.findAll(file.code).map { it.groupValues[1] }.toList()

    // the name of a store must be readable here: one that is not would pass without a row
    fun stores(regex: Regex, domain: String, path: (String) -> String) = found(regex).map { argument ->
      val value = checkNotNull(valueOf(argument, file)) { "${file.relativePath}: the name of the store '$argument' is not a constant" }
      StorageName(path(value), domain, file.relativePath)
    }

    val inDirectories = found(FILE_IN_DIRECTORY).mapNotNull { valueOf(it, file) }
    stores(PREFERENCES, "sharedpref") { "$it.xml" } +
      stores(DATA_STORE, "file") { "datastore/$it.preferences_pb" } +
      (inDirectories + found(FILE_LITERAL))
        .filterNot { it.substringAfterLast('/').firstOrNull() in setOf(null, '$', '.', '-') }
        .map { StorageName(it.replace(Regex("""\$\{[^}]*}|\$\w+"""), "1"), null, file.relativePath) }
  }.distinct()
}
