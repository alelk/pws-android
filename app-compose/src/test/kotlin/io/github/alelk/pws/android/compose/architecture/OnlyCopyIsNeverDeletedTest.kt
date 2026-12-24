package io.github.alelk.pws.android.compose.architecture

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe

/**
 * Lock L8 (plan 2026-12-23, step 20): the only copy of the user's data is never deleted or overwritten. Every line of
 * `:app-compose` and `:data:db-android` that deletes, renames, replaces or overwrites a file, a table or a key is in [KNOWN]
 * with the reason why nothing is lost there; compared by exact equality, line by line.
 *
 * A new line is a decision: answer "where is the other copy at this moment", then add it. That an old database is never
 * opened with Android's own handler, which deletes a damaged file, is held by [DamagedFileHandlersTest].
 *
 * See it red: put `dbFile.delete()` into `openReadOnlyDatabase.kt` and run
 * `./gradlew :app-compose:testRuDebugUnitTest --tests '*OnlyCopyIsNeverDeletedTest'`, then revert.
 */
class OnlyCopyIsNeverDeletedTest :
  FunSpec({
    val sources = scanFiles("app-compose/src", "data/db-android/src").filter { it.isProduction() }
    val found = sources.flatMap { file -> file.code.destructiveLines().map { file.relativePath.substringAfterLast('/') to it } }

    test("guard: both modules are scanned and today's places are found") {
      listOf("app-compose/src/main/", "app-compose/src/rustore/", "data/db-android/src/main/").forEach { dir ->
        withClue(dir) { sources.any { it.relativePath.startsWith(dir) } shouldBe true }
      }
      found.size shouldBeGreaterThanOrEqual FLOOR
    }

    test("guard: each way to lose a file, a table or a key is seen; reading is not") {
      LOSING.lines().filter { it.destructiveLines().isEmpty() }.shouldBeEmpty()
      HARMLESS.lines().filterNot { it.destructiveLines().isEmpty() }.shouldBeEmpty()
    }

    test("every such line is known, with a reason") {
      val known = KNOWN.flatMap { place -> List(place.times) { place.file to place.line } }
      withClue("not in KNOWN: where is the other copy at that moment?") { (found.minusEach(known)).shouldBeEmpty() }
      withClue("in KNOWN and not in the code any more: remove") { (known.minusEach(found)).shouldBeEmpty() }
      KNOWN.filter { it.reason.isBlank() }.shouldBeEmpty()
    }
  })

private const val FLOOR = 8

private val DESTRUCTIVE = Regex(
  listOf(
    """\bdelete\(|::delete\b""", """\bdelete(?:Recursively|IfExists|OnExit|Database\w*|File|SharedPreferences|Entry)\b""",
    """\brenameTo\b|\brename\(""", """\bcopy(?:To|Recursively)\b""", """\bFiles\.(?:move|copy|write)""",
    """\bwrite(?:Bytes|Text|Durably)\b""", """\bFileOutputStream\(""", """\bRandomAccessFile\(""", """\bopenFileOutput\(""",
    """\.(?:outputStream|bufferedWriter|printWriter|writer)\(""",
    """\bclearAllTables\b""", """\bfallbackToDestructive\w*""", """\.clear\(\)""",
    // the stored passphrase of the database, and the key that has encrypted it
    """\bputString\(KEY_PREF\b""", """\bgenerateKey\(\)""",
  ).joinToString("|"),
)

/** An import and the name of a declared function are not uses; the rest of the declaration may be: `fun wipe() = file.delete()`. */
private val NOT_A_USE = Regex("""^import .*|\bfun (?:<[^>]*> )?[\w.<>?]+""")

private fun String.destructiveLines(): List<String> = lines().map { it.trim() }.filter { DESTRUCTIVE.containsMatchIn(it.replace(NOT_A_USE, "")) }

private const val LOSING = """file.delete()
files.forEach(File::delete)
with(file) { delete() }
private fun wipe(file: File) = file.delete()
moveWith(File::renameTo)
dir.deleteRecursively()
context.deleteDatabase(name)
context.deleteSharedPreferences(name)
keyStore.deleteEntry(alias)
from.renameTo(to)
rename(from, to)
from.copyTo(to, overwrite = true)
Files.move(from, to)
file.writeBytes(bytes)
write: (File, ByteArray) -> Unit = ::writeDurably,
FileOutputStream(file).use { }
file.outputStream()
database.clearAllTables()
builder.fallbackToDestructiveMigration(true)
prefs.edit().clear().commit()
prefs.edit().putString(KEY_PREF, value).commit()
KeyGenerator.getInstance(algorithm).generateKey()"""

private const val HARMLESS = """file.readBytes()
file.exists()
file.inputStream()
song.copy(edited = true)
import java.io.FileOutputStream
internal fun writeDurably(file: File, bytes: ByteArray) {
isDeleted = true"""

/** What is left of the list after each of [others] has taken away one element equal to it. */
private fun <T> List<T>.minusEach(others: List<T>): List<T> = toMutableList().also { rest -> others.forEach { rest.remove(it) } }

/** [reason]: where the user's data is when this [line] runs. */
private class Place(val file: String, val line: String, val reason: String, val times: Int = 1)

private const val STAGED = "a staged file; until the rename the data is in `pending`, after a failed import in the user's own file"
private const val ATOMIC = "the new content is whole and on the disk; the callers keep the old one aside or it is already applied (step 17)"
private const val HALF_CREATED = "a database without one record: user_version = 0, checked by opening it"
private const val QUARANTINE = "the source is moved, or copied and then deleted; it stays in legacy-migrated"

private const val SET_ASIDE = "the user's own decision (step 20.5): the files go to `unopened`, only to a name that is not taken; the user's data is in" +
  " the pending restore by then"

/** A new entry is a decision of the orchestrator of the plan. */
private val KNOWN: List<Place> = listOf(
  Place("PendingRestore.kt", "files.nextRest.delete()", STAGED, times = 3),
  Place("PendingRestore.kt", "if (isOriginalNew) files.original.delete()", "written a moment ago from the file the user still has"),
  Place("PendingRestore.kt", "if (rest != null) rename(files.nextRest, files.pending)", ATOMIC),
  Place(
    "PendingRestore.kt",
    "if (rest == null) files.deletePending() else rename(files.nextRest, files.pending)",
    "the part has just been committed; the whole copy is in `original`",
  ),
  Place("PendingRestore.kt", "write: (File, ByteArray) -> Unit = ::writeDurably,", ATOMIC),
  Place("PendingRestoreFiles.kt", "if (!pending.delete()) throw IOException(\"\${pending.name} cannot be deleted\")", "the whole text is in `original`"),
  Place("PendingRestoreFiles.kt", "FileOutputStream(temporary).use {", "a temporary file"),
  Place(
    "PendingRestoreFiles.kt",
    "if (!temporary.renameTo(file)) throw IOException(\"\${temporary.name} cannot be renamed to \${file.name}\")",
    ATOMIC,
  ),
  Place("PendingRestoreFiles.kt", "temporary.delete()", "a temporary file"),
  Place("PendingRestoreFiles.kt", "rename(from, to)", "move(): refuses when there is something at the target"),
  Place("PendingRestoreFiles.kt", "if (!from.renameTo(to)) throw IOException(\"\${from.name} cannot be renamed to \${to.name}\")", ATOMIC),
  Place(
    "SafetyCopy.kt",
    "private val write: (File, ByteArray) -> Unit = ::writeDurably,",
    "a new copy of what the database holds; never an empty or partial one over records, an unreadable one is kept aside first",
  ),
  Place("BackupFileActions.kt", "withContext(ioDispatcher) { File(cacheDir, tempName).writeText(text) }", "a temporary file of the export"),
  Place("BackupFileActions.kt", "output.use { out -> file.inputStream().use { it.copyTo(out) } }", "to the file the user has chosen for the export"),
  Place("BackupFileActions.kt", "file.delete()", "a temporary file of the export"),
  Place(
    "migrateDataFromPrevDatabase.kt",
    "if (target.exists()) target.delete()",
    "NOT SAFE: an older quarantined database of the same name is lost; goes away in step 21.4",
  ),
  Place("migrateDataFromPrevDatabase.kt", "if (!source.renameTo(target)) {", QUARANTINE),
  Place("migrateDataFromPrevDatabase.kt", "source.copyTo(target, overwrite = true)", QUARANTINE),
  Place("migrateDataFromPrevDatabase.kt", "source.delete()", QUARANTINE),
  Place("discardHalfCreatedDatabase.kt", "return deleteDatabaseFiles(dbFile)", HALF_CREATED),
  Place("discardHalfCreatedDatabase.kt", "val deleted = dbFile.delete()", HALF_CREATED),
  Place(
    "discardHalfCreatedDatabase.kt",
    "listOf(\"-journal\", \"-wal\", \"-shm\").forEach { suffix -> File(dbFile.path + suffix).delete() }",
    HALF_CREATED,
  ),
  Place(
    "discardHalfCreatedDatabase.kt",
    "dbFile.parentFile?.listFiles { file -> file.name.startsWith(\"\${dbFile.name}-mj\") }?.forEach { it.delete() }",
    HALF_CREATED,
  ),
  Place("DatabaseFiles.kt", "private fun move(from: File, to: File, rename: (File, File) -> Boolean = File::renameTo) {", SET_ASIDE),
  Place("DatabaseFiles.kt", "if (to.exists() || !rename(from, to)) throw IOException(\"\${from.name} cannot be moved to \$to\")", SET_ASIDE),
  Place(
    "DatabaseOpener.kt",
    "fun setAside(renewKey: () -> DatabaseKey, rename: (File, File) -> Boolean = File::renameTo): DatabaseOpening.Failed? = synchronized(this) {",
    SET_ASIDE,
  ),
  Place("KeyManager.kt", "FileOutputStream(temporary).use {", "a temporary file: the copy of the file of the passphrase"),
  Place("KeyManager.kt", "temporary.renameTo(copy)", "to a number that no copy has; the file of the passphrase itself stays"),
  Place("KeyManager.kt", ".putString(KEY_PREF + suffix, old)", "the first `.old.<n>` that is not taken"),
  Place(
    "KeyManager.kt",
    ".putString(KEY_PREF, encode(passphrase.encrypted))",
    "the old value goes to `db_passphrase.old.<n>` in the same commit; the whole file has been copied",
  ),
  Place("KeyManager.kt", ".putString(KEY_PREF, old)", "the new value did not get to the disk: the old one is put back into the memory"),
  Place("KeyManager.kt", "}.generateKey(),", "DatabaseKeys.save() gives only an alias that no stored value, present or old, refers to"),
)
