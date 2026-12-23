package io.github.alelk.pws.database

import timber.log.Timber
import java.io.File

/** Where the database lies on the disk. Only `java.io`, so what is decided by it is tested on a plain JVM. */
internal class DatabaseFiles(private val database: File) {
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
}
