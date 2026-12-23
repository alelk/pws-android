package io.github.myorg.myapp.data.db

import androidx.room3.Database
import androidx.room3.RoomDatabase
import androidx.room3.migration.Migration

/**
 * The schema version — ONE constant, read by `@Database(version)`, by [DatabaseFactory] (the
 * "version this build expects") and by the user-facing backup manifest (`schema_version`, informative).
 * Two copies of this number drift; the compiler keeps one honest.
 */
const val SCHEMA_VERSION: Int = 1

/**
 * The app's Room database. `exportSchema = true` writes `schemas/<FQN>/<SCHEMA_VERSION>.json` at
 * compile time (KSP); the file is committed and frozen once the version has shipped
 * (`SchemaFreezeTest`). After the freeze any entity change is version N+1 + a [Migration] in
 * [MIGRATIONS] + a test — never an edit of a shipped version.
 *
 * Opened only through [DatabaseFactory.open]; the per-target builder is `appDatabaseBuilder`
 * (`androidMain` / `jvmMain`). No other code calls `build()` on a `RoomDatabase.Builder`.
 */
@Database(
    entities = [
        RecordEntity::class,
        AttachmentEntity::class,
        TombstoneEntity::class,
    ],
    // views = [RecordSummaryView::class],   // views are part of the exported schema and its identityHash too
    version = SCHEMA_VERSION,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun recordDao(): RecordDao

    abstract fun attachmentDao(): AttachmentDao

    abstract fun tombstoneDao(): TombstoneDao
}

/**
 * Every migration the app ships, in order. [DatabaseFactory] passes this list to the builder and
 * `OpenFrozenSchemaTest` runs the same list from every frozen version to [SCHEMA_VERSION] — one
 * list, so the test cannot pass with a migration the app does not have.
 *
 * Rules for a step N -> N+1 on SQLite (see references/schema-freeze.md):
 * - a new column on an existing table is nullable or has a DEFAULT; changing a type or dropping
 *   NOT NULL means rebuilding the table (and its dependants) — treat as a decision, not a tweak;
 * - the step never changes the meaning of stored values (units, enum keys, date formats);
 * - one `Migration(N, N + 1)` per version; auto-migrations are allowed only with the same tests.
 */
val MIGRATIONS: List<Migration> = emptyList()
