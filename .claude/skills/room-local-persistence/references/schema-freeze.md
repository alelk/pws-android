# Schema freeze — hash pair plus a real migrate-and-open

## The defect this exists for

An embedded database carries a fingerprint of the schema it was created with (Room: `identityHash`,
stored in the `room_master_table`). On open, the ORM compares the fingerprint of the compiled
entities with the one in the file; a mismatch at the *same* version number is reported as an
integrity failure — the file is treated as corrupt.

Now the mine: a developer (or an agent) touches an entity that belongs to a version that has already
shipped — adds an index, flips a nullability, reorders a composite key. Nothing fails: the build is
green, the schema export is silently rewritten, every test creates a fresh database from the new
entities and passes. On every user's device the next launch computes a different identity hash from
the one in their file, and the open fails with a generic integrity error against the only copy of
their data. With a destructive fallback configured it is worse: the file is deleted "to recover".

A server has the same class of problem and solves it with migration-tool checksums over files that
already ran. A client has no migration history table to compare against and nothing ran "already"
except on devices you cannot see. So the freeze lives in the repository as a test.

## Lock 1 — the closed registry (`SchemaFreezeTest`)

```kotlin
internal val FROZEN: Map<Int, FrozenSchema> = mapOf(
    1 to FrozenSchema(sha256 = "37dff002…", identityHash = "4cb7ee0d…"),
)
```

- Key = shipped schema version; value = SHA-256 of the committed exported schema file **and** the
  engine's identity hash read from inside it. Two hashes, because they fail differently: the file
  hash catches any edit of the export (including a reformat or an index rename that does not change
  the identity); the identity hash is the value the device will actually compare.
- **Append-only.** An entry never changes. Editing one is the admission that shipped devices will
  fail to open — that is a decision with a migration, not a test chore. Code review treats a diff
  of a `FROZEN` line like a diff of a golden sample ([`format-locks`](../../format-locks/SKILL.md)).
- Every version below the current one must be in the map (`(1 until SCHEMA_VERSION)` minus keys is
  empty); a version above the current one cannot be in the map.
- Floors: the exported directory is non-empty and `max(exported) == SCHEMA_VERSION` — a moved
  `schemas/` directory or an unconfigured export is red, not a vacuous pass.
- Record the freeze date and release next to each entry in a comment; it is the only history there is.

Template: [`SchemaFreezeTest.kt`](../templates/db-test/SchemaFreezeTest.kt), helpers in
[`SchemaFiles.kt`](../templates/db-test/SchemaFiles.kt).

## Lock 2 — the chain actually works (`OpenFrozenSchemaTest`)

Equal hashes prove the *file* did not change. They do not prove that a database written by build N
opens under build N+3. For every exported version N the test:

1. builds a real, empty database from `N.json` with the engine's own harness
   (`MigrationTestHelper.createDatabase(N)`),
2. runs the app's own `MIGRATIONS` list forward to `SCHEMA_VERSION` and validates the result
   against `SCHEMA_VERSION.json` (`runMigrationsAndValidate`),
3. opens the resulting file through the **production** opening point — the factory sets the driver,
   adds the same migrations, opens eagerly, and Room compares the identity hash with the compiled
   entities — and performs one DAO read,
4. asserts `user_version == SCHEMA_VERSION`.

Step 2 alone is what Room's documentation shows; step 3 is what the user's device does. They differ:
validation compares against an exported JSON, the open compares against the compiled classes, and
the migration list the test passes must be the one the app ships (`MIGRATIONS` lives in main code,
next to `AppDatabase`, used by both). With no migrations yet the test still earns its place: for
version 1 it says "`1.json` equals the compiled entities".

A version whose chain does not reach the current schema fails here by itself, which replaces a
hand-kept "versions with a migration test" ratchet; keep such a ratchet only if the per-version
tests live in different files and you want the missing one named.

**Data migrations.** When a step moves or rewrites rows (split a column, re-key an enum, change
units), add a data test: a committed sample file `db/v<N>-sample.db` written by build N with every
field non-default, migrated in the test, every row compared with an expected JSON. DDL-only steps
are covered by the chain test.

Template: [`OpenFrozenSchemaTest.kt`](../templates/db-test/OpenFrozenSchemaTest.kt).

## Lock 3 — no destructive fallback (`NoDestructiveMigrationTest`)

`fallbackToDestructiveMigration*` turns every one of the failures above into silent data loss. A
source scan over the production sources of every module that can build or configure the builder
(data module, DI, shell), compared by exact equality with an empty `KNOWN_VIOLATIONS`, with a floor
that each module directory was actually visited. Template:
[`NoDestructiveMigrationTest.kt`](../templates/db-test/NoDestructiveMigrationTest.kt).

Add the companion scan: `databaseBuilder(` / `inMemoryDatabaseBuilder(` / `.build()` on a
`RoomDatabase.Builder` only inside the factory and the per-target builder files. One door, or the
version check and the snapshot are decoration.

## Rules for a step N → N+1 on SQLite

SQLite's `ALTER TABLE` is narrow, and Room's validation is exact. What is cheap, what is a decision:

| Change                                                                 | Cost                     | Rule                                                                                                                                                   |
|------------------------------------------------------------------------|--------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------|
| new table                                                              | cheap                    | new entity, `CREATE TABLE` in the step; the exported JSON must match the entity to the letter (defaults, `NOT NULL`, affinity)                         |
| new column                                                             | cheap                    | nullable, or `NOT NULL` **with a `DEFAULT`**; the entity default and the SQL default must agree                                                        |
| new index / view                                                       | cheap                    | still part of the identity hash → still a version bump                                                                                                 |
| rename / retype column, drop `NOT NULL`, change a `CHECK`, change a FK | expensive                | rebuild: `CREATE new` → `INSERT … SELECT` → `DROP old` → `RENAME`, foreign keys off for the step, dependants rebuilt too — write it down as a decision |
| change the meaning of stored values (units, enum keys, date format)    | forbidden in a migration | that is a data migration with its own test, and the stored vocabulary is pinned anyway ([`format-locks`](../../format-locks/SKILL.md))                 |
| auto-migration                                                         | allowed                  | only with the same chain test — generated SQL is still shipped SQL                                                                                     |

Pin the current schema's invariants (table list, column names and nullability) in a `SchemaRulesTest`
read from the exported JSON, so an unintended entity change is named before it reaches the freeze.

## Before the first release: the baseline

Until a build with data is on someone's device, version 1 is a **baseline**: entities are edited in
place, `1.json` is regenerated by the build, the version does not move, there is no migration — the
same policy as a server's baseline migrations before first deploy
([`pre-deploy-schema-policy`](../../pre-deploy-schema-policy/SKILL.md)). The last edit lands, the
pair is computed and written into `FROZEN`, every tester reinstalls one last time, and from that
day the only legal change is N+1. If a late fix has to unfreeze (the evidence project did this once,
before release), do it explicitly: new pair, comment with the date, every installed copy
reinstalled — never quietly.

Evidence: a ratchet test `SchemaFreezeTest` with a closed `FROZEN` map (SHA-256 + `identityHash`,
version 1 frozen, unfrozen once before release for a composite-FK change, re-frozen); the
companion `OpenFrozenSchemaTest` building each exported version with `MigrationTestHelper`,
migrating, validating and opening through `DatabaseFactory.open`; `NoDestructiveMigrationTest`
over three modules with an empty ratchet.
