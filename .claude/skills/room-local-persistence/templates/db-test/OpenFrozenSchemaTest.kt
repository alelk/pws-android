package io.github.myorg.myapp.data.db.migration

import androidx.room3.testing.MigrationTestHelper
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import io.github.myorg.myapp.data.db.AppDatabase
import io.github.myorg.myapp.data.db.DatabaseFactory
import io.github.myorg.myapp.data.db.DatabaseOpening
import io.github.myorg.myapp.data.db.MIGRATIONS
import io.github.myorg.myapp.data.db.SCHEMA_VERSION
import io.github.myorg.myapp.data.db.appDatabaseBuilder
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlin.io.path.Path

/**
 * The freeze is proven by migrating and opening, not only by hashing. For EVERY exported version N:
 * a real empty database is built from `N.json` (the engine's own harness), the app's [MIGRATIONS]
 * run it forward to [SCHEMA_VERSION], the result is validated against `SCHEMA_VERSION.json`
 * (`runMigrationsAndValidate`), and then the file is opened through the production opening point,
 * which makes Room compare the file's identity hash with the compiled entities.
 *
 * Mine: hashes untouched, but the migration list is incomplete (a version with no step), or a
 * step builds a table that differs from the entity (validation only compares to the exported
 * JSON; the open through the factory is what the user's device will do). With no migrations yet,
 * the test for version 1 is "1.json equals the compiled entities".
 *
 * Replaces a separate "every version > 1 has a migration test" ratchet: a version whose chain does
 * not reach the current schema fails here by itself.
 */
class OpenFrozenSchemaTest :
    FunSpec({
        test("an exported schema exists for every version 1..SCHEMA_VERSION (guard against a vacuous pass)") {
            exportedSchemaVersions() shouldBe (1..SCHEMA_VERSION).toList()
        }

        exportedSchemaVersions().forEach { version ->
            test("a database built from $version.json migrates to $SCHEMA_VERSION, validates, and opens through the factory") {
                val file = newDatabaseFile("frozen-v$version-")
                val helper =
                    MigrationTestHelper(Path(SCHEMAS_ROOT), file.toPath(), BundledSQLiteDriver(), AppDatabase::class)
                helper.createDatabase(version).close()
                helper.runMigrationsAndValidate(SCHEMA_VERSION, MIGRATIONS).close()

                val opening = DatabaseFactory.open(file.absolutePath, appDatabaseBuilder(file.absolutePath))
                val database = opening.shouldBeInstanceOf<DatabaseOpening.Opened<AppDatabase>>().database
                try {
                    database.recordDao().count() shouldBe 0 // one real read through a DAO
                } finally {
                    database.close()
                }
                userVersionOf(file) shouldBe SCHEMA_VERSION
            }
        }
    })

// When a migration moves or rewrites DATA (not only DDL), add a data test next to this one: a
// committed sample file `src/jvmTest/resources/db/v<N>-sample.db` filled by build N, migrated here,
// then every row compared with `expected-v<N>.json`. DDL-only steps are covered above.
