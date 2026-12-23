package io.github.alelk.pws.android.compose.architecture

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder

/**
 * Rule (DS18, plan 2026-12-23, step 17.4): what the app does with a damaged file is chosen per store.
 * - `app-settings` starts afresh: without a handler every read and write throws and the app never starts (S1).
 * - `pws-app-preferences` (RuStore paid status) NEVER gets a handler: replacing the file loses the purchase.
 * - a previous database is opened with a handler of our own: Android's default one DELETES the file (M8).
 *
 * A new DataStore or a new open of a database with Android's driver is a decision: add it here in the same change.
 *
 * See it red: remove the `corruptionHandler` of `app-settings` in `ThemePreferences.kt`, or the last argument
 * of `openDatabase` in `openReadOnlyDatabase.kt`, run `./gradlew :app-compose:testRuDebugUnitTest`, then revert.
 */
class DamagedFileHandlersTest :
  FunSpec({
    val production =
      scanFiles("app-compose/src", "data").filter { file ->
        val segments = file.relativePath.split('/')
        val setName = segments.getOrNull(segments.indexOf("src") + 1).orEmpty()
        !setName.startsWith("test") && !setName.startsWith("androidTest") && !setName.startsWith("commonTest")
      }

    test("only app-settings replaces a damaged file; the purchases file never does") {
      production.flatMap { it.code.dataStores() } shouldContainExactlyInAnyOrder
        listOf("app-settings" to true, "pws-app-preferences" to false)
    }

    test("every open of a database with Android's driver passes a corruption handler") {
      val opens = production.flatMap { file -> file.code.frameworkOpens().map { file.relativePath to it } }
      withClue("opens of a database: $opens") {
        opens shouldContainExactly
          listOf("data/db-android/src/main/kotlin/io/github/alelk/pws/database/openReadOnlyDatabase.kt" to true)
      }
      // It has no place for our handler in the form the app would use it, so it is not used at all.
      production.violations { "openOrCreateDatabase" in it.code }.shouldBeEmpty()
    }

    test("scan guard: stores and opens with and without a handler are told apart") {
      """
        val a by preferencesDataStore(name = "a")
        val b by preferencesDataStore(name = "b", corruptionHandler = ReplaceFileCorruptionHandler { f(it, ")") })
        val c = PreferenceDataStoreFactory.create(produceFile = { file })
      """.dataStores() shouldContainExactly listOf("a" to false, "b" to true, "?" to false)

      val imports = "import android.database.sqlite.SQLiteDatabase as Framework\n"
      (
        imports + """
          Framework.openDatabase(path, null, Framework.OPEN_READONLY)
          Framework.openDatabase(path, null, Framework.OPEN_READONLY, null)
          Framework.openDatabase(path, null, Framework.OPEN_READONLY, DatabaseErrorHandler { log(it, ",") })
          SQLCipher.openDatabase(path, key, null, 0, null)
        """
        ).frameworkOpens() shouldContainExactly listOf(false, false, true)
    }
  })

/** Every DataStore created in the code: its name (`?` when it has none) and whether a corruption handler is given. */
private fun String.dataStores(): List<Pair<String, Boolean>> = DATA_STORE.findAll(this)
  .map { call ->
    val arguments = argumentsAt(call.range.last + 1)
    val name = arguments.firstNotNullOfOrNull { STORE_NAME.matchEntire(it)?.groupValues?.get(1) } ?: "?"
    name to arguments.any { "CorruptionHandler" in it }
  }.toList()

/** Every `openDatabase` of Android's own `SQLiteDatabase` (not SQLCipher's): whether a corruption handler is given. */
private fun String.frameworkOpens(): List<Boolean> {
  val import = FRAMEWORK_IMPORT.find(this)
  val names = listOfNotNull(
    Regex.escape("android.database.sqlite.SQLiteDatabase"),
    import?.let { it.groupValues[1].ifEmpty { "SQLiteDatabase" } },
  )
  return Regex("""(?<![\w.])(?:${names.joinToString("|")})\.openDatabase\s*\(""").findAll(this)
    .map { call ->
      val arguments = argumentsAt(call.range.last + 1)
      arguments.size == 4 && arguments.last() != "null"
    }.toList()
}

/** Splits the argument list that starts at [start] by its top-level commas; string literals are skipped as a whole. */
private fun String.argumentsAt(start: Int): List<String> {
  val arguments = mutableListOf("")
  var depth = 0
  for (token in TOKEN.findAll(this, start).map { it.value }) {
    if (depth == 0 && token == ")") break
    if (depth == 0 && token == ",") {
      arguments += ""
    } else {
      if (token in listOf("(", "{", "[")) depth++
      if (token in listOf(")", "}", "]")) depth--
      arguments[arguments.lastIndex] += token
    }
  }
  return arguments.map { it.trim() }.filter { it.isNotEmpty() }
}

private val DATA_STORE =
  Regex(
    """\b(?:preferencesDataStore|dataStore|multiProcessDataStore""" +
      """|(?:Preference|MultiProcess)?DataStoreFactory\.create)\s*\(""",
  )
private val STORE_NAME = Regex("""(?:(?:name|fileName)\s*=\s*)?"([^"]+)"""")
private val FRAMEWORK_IMPORT =
  Regex("""import\s+android\.database\.sqlite\.SQLiteDatabase(?:[ \t]+as[ \t]+(\w+))?[ \t]*\n""")
private val TOKEN = Regex(""""(?:\\.|[^"\\])*"|[\s\S]""")
