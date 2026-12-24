package io.github.alelk.pws.android.compose.di

/** After [ensure] a power cut does not undo what has been committed to the database; an exception - it may. */
internal fun interface CommitDurability {
  suspend fun ensure()
}
