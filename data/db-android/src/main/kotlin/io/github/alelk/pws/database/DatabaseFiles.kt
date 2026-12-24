package io.github.alelk.pws.database

import timber.log.Timber
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Where the database lies on the disk, and how it is set aside when the user starts afresh. Only `java.io`, so what is decided by
 * it is tested on a plain JVM.
 *
 * The files of a database that is set aside go to `unopened/moving` one by one, `pws.db` last, and then the directory gets the time
 * for its name. So whatever cuts the move off, [settle] knows what it was: `pws.db` in its place and not in `moving` - the move was not
 * finished, and without its `-wal` the database lacks the last changes of the user.
 */
internal class DatabaseFiles(private val database: File) {
  /** What the app has set aside: databases, a directory each, and copies of the file of the passphrase. The app never reads them. */
  val unopened = File(database.parentFile, UNOPENED)

  private val moving = File(unopened, "moving")

  /** An empty file is not a database: nothing has been encrypted into it, any passphrase will do. */
  fun exists(): Boolean = database.length() > 0L

  /** Ensures the database directory exists before Room tries to create the file. */
  fun ensureDirectory() {
    val dbDir = database.parentFile ?: return
    if (!dbDir.exists()) {
      check(dbDir.mkdirs() || dbDir.exists()) { "failed to create database dir $dbDir" }
      Timber.i("created database dir: $dbDir")
    }
  }

  /**
   * Moves the database with its side files to `unopened/<time>/`. The database goes last: SQLite deletes a `-wal` that it finds next to
   * no database. After an exception [settle] puts it right; until then the database must not be opened.
   */
  fun setAside(rename: (File, File) -> Boolean) {
    settle()
    if (!database.exists()) return
    if (!moving.isDirectory && !moving.mkdirs()) throw IOException("$moving cannot be made")
    val sideFiles = checkNotNull(database.parentFile).filesInside().filter { it.isFile && it.name.startsWith("${database.name}-") }
    (sideFiles + database).forEach { move(it, File(moving, it.name), rename) }
    move(moving, freeDirectory(), rename)
  }

  /** Before every opening: a move that was cut off is undone while the database is in its place, and brought to its end when it is not. */
  fun settle() {
    if (!moving.exists()) return
    val moved = moving.filesInside()
    if (moved.isEmpty()) return
    // A side file that is there again belongs to a database opened since: the old one must not take its place.
    val isUndone = database.exists() && moved.none { it.name == database.name || inPlace(it).exists() }
    if (isUndone) moved.forEach { move(it, inPlace(it)) } else move(moving, freeDirectory())
    Timber.w("a database was being set aside and was cut off; put back: $isUndone")
  }

  private fun inPlace(moved: File) = File(database.parentFile, moved.name)

  private fun freeDirectory(): File {
    val time = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
    return generateSequence(1) { it + 1 }.map { File(unopened, if (it == 1) time else "$time-$it") }.first { !it.exists() }
  }
}

private const val UNOPENED = "unopened"

/** Has a database been set aside in the directory [databases]. What cannot be told is taken for yes. */
internal fun hasSetAsideDatabase(databases: File): Boolean {
  val unopened = File(databases, UNOPENED)
  return unopened.exists() && unopened.listFiles()?.any { it.isDirectory && !it.list().isNullOrEmpty() } != false
}

/** A directory that cannot be read is not an empty one. */
private fun File.filesInside(): List<File> = listFiles()?.toList() ?: throw IOException("$this cannot be read")

/** `renameTo` replaces an existing file silently; here nothing may be replaced. */
private fun move(from: File, to: File, rename: (File, File) -> Boolean = File::renameTo) {
  if (to.exists() || !rename(from, to)) throw IOException("${from.name} cannot be moved to $to")
}
