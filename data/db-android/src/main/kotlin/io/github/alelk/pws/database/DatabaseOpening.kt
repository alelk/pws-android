package io.github.alelk.pws.database

/** What an attempt to open the database has come to. */
sealed interface DatabaseOpening<out D : Any> {
  class Ready<out D : Any>(val database: D) : DatabaseOpening<D>

  /** Nothing is remembered of it, the next attempt starts from the beginning. The message of [cause] may quote the user's data. */
  class Failed(val reason: DatabaseFailure, val cause: Throwable) : DatabaseOpening<Nothing>
}

/** Why the database did not open; [id] is the word for it in telemetry. */
enum class DatabaseFailure(val id: String) {
  /** The disk is full. */
  NoSpace("no_space"),

  /** The passphrase is not known now, or any other error that a later attempt may not have. */
  KeyUnavailable("key_unavailable"),

  /** The passphrase will not come back. */
  KeyLost("key_lost"),

  /** The file is not a database for this passphrase, is damaged, or Room refuses its schema. Trying again will not help. */
  Unreadable("unreadable"),
}
