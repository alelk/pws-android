package io.github.myorg.myapp.data.db.migration

import io.github.myorg.myapp.data.db.SCHEMA_VERSION
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe

/**
 * Freeze of every shipped schema version. For each entry of [FROZEN] the SHA-256 of `N.json` and
 * the `identityHash` inside it equal the pinned pair.
 *
 * Mine: someone edits an entity that belongs to an already-shipped version. KSP silently rewrites
 * `N.json` and its identityHash, the build is green, and on every user's device the next launch
 * fails Room's integrity check ("Room cannot verify the data integrity") against the only copy of
 * their data. Here it is a red build with the instruction: new version N+1, `Migration(N, N+1)`,
 * migration test, pre-migration snapshot — not an edit of version N.
 *
 * [FROZEN] is append-only: an entry, once written, never changes. Before the first release the
 * current version may still be edited in place and is NOT in the map; it enters the map on the day
 * the build ships (the last reinstall).
 */
class SchemaFreezeTest :
    FunSpec({
        test("schemas are exported and SCHEMA_VERSION is the newest (guard against a vacuous pass)") {
            val versions = exportedSchemaVersions()
            versions.isEmpty() shouldBe false
            versions.max() shouldBe SCHEMA_VERSION
        }

        test("version 1 is frozen; every version but the current one is frozen") {
            FROZEN.keys shouldContain 1
            (1 until SCHEMA_VERSION).filterNot { it in FROZEN }.shouldBeEmpty()
        }

        test("no frozen version is newer than the app's schema") {
            FROZEN.keys.forEach { version -> withClue("version $version") { (version <= SCHEMA_VERSION) shouldBe true } }
        }

        test("frozen schemas are unchanged: SHA-256 of the file and identityHash") {
            FROZEN.forEach { (version, frozen) ->
                withClue("$version.json changed — ship a new schema version with a migration, do not edit version $version") {
                    sha256Hex(schemaFile(version).readBytes()) shouldBe frozen.sha256
                    identityHashOf(version) shouldBe frozen.identityHash
                }
            }
        }
    })

/** A frozen schema: file hash and the engine's identity hash — both, so neither can drift alone. */
internal data class FrozenSchema(
    val sha256: String,
    val identityHash: String,
)

/**
 * Shipped schema versions. ONLY appended; an entry never changes. Record the date and the release
 * next to each entry so the history reads from the test. Fill the pair from the committed `N.json`
 * (`sha256sum schemas/<FQN>/N.json`; identityHash is a field in the file) on the freeze day.
 */
internal val FROZEN: Map<Int, FrozenSchema> =
    mapOf(
        1 to
            FrozenSchema(
                sha256 = "<sha256 of schemas/<FQN>/1.json on release day>",
                identityHash = "<identityHash field of 1.json>",
            ),
    )
