// androidMain
package io.github.myorg.myapp.data.db

import android.content.Context
import androidx.room3.Room
import androidx.room3.RoomDatabase

/**
 * Builder for the `android` target. The shell supplies the context and the absolute path
 * (`File(filesDir, "app.db").absolutePath`) — the data module does not decide where the file lives.
 * The builder is NOT built here: only [DatabaseFactory.open] calls `build()`, after the version
 * check and the pre-migration snapshot.
 */
fun appDatabaseBuilder(
    context: Context,
    path: String,
): RoomDatabase.Builder<AppDatabase> = Room.databaseBuilder<AppDatabase>(context, path)
