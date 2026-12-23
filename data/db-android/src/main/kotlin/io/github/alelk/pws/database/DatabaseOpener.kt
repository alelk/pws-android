package io.github.alelk.pws.database

/**
 * Opens the database once and remembers it; an attempt that throws is not remembered, the next call tries again.
 * No Android here, so its locks (`DatabaseOpenerTest`) run on a plain JVM; the Android side is [PwsDatabaseProvider].
 *
 * @param keys the passphrase of the database
 * @param openDatabase makes a database out of the passphrase
 */
internal class DatabaseOpener<D : Any>(
  private val keys: () -> ByteArray,
  private val openDatabase: (passphrase: ByteArray) -> D,
  private val files: DatabaseFiles,
) {
  @Volatile
  private var opened: D? = null

  fun open(): D = opened ?: synchronized(this) {
    opened ?: run {
      files.ensureDirectory()
      openDatabase(keys()).also { opened = it }
    }
  }
}
