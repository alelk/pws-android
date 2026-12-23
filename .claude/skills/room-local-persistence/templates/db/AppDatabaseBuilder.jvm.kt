// jvmMain (desktop target and JVM tests)
package io.github.myorg.myapp.data.db

import androidx.room3.Room
import androidx.room3.RoomDatabase

/** Builder for the `jvm` target; same contract as the Android one — built only by [DatabaseFactory.open]. */
fun appDatabaseBuilder(path: String): RoomDatabase.Builder<AppDatabase> = Room.databaseBuilder<AppDatabase>(path)
