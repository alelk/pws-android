---
name: format-locks
description: >-
  Use when a project keeps serialised names or shapes that a harmless-looking rename breaks while nothing fails - a server's JSONB columns and wire enums, or a client-only app's Room/SQLite enum values and DataStore/Preferences keys read by the next launch of the same app. Kotlin/Ktor + PostgreSQL: hand-written golden samples per JSONB column and sealed variant (pm-golden/table.column[.variant[.label]].json) re-encoded to the same tree, registry == information_schema jsonb columns, variants == serializer descriptor, SQL-read keys, append-only samples, @EncodeDefault(NEVER); wire-vocabulary.txt by reflection over api:mapping imports, VocabularyTest vs pg_constraint, ApiErrorCodes/ValidationReasons, ErrorCodeLiteralTest, ErrorReasonTest. Android/KMP offline-first: append-only enum-keys.txt ratchet over persisted enum keys (EnumKeysRatchetTest), pinned settings-store key set (StableKeysTest). Apply with architecture-fitness-tests; the server variant also with exposed-postgres, ktor-api-contract.
metadata:
  version: "1.1.0"
  requires: "exposed-postgres, ktor-api-contract, architecture-fitness-tests, kotlin-testing-strategy"
  project-types: "ktor-server, multi-tenant-saas, kmp-client, android-app, offline-first-app"
---

# Format Locks

## When to use

Some names and shapes are a contract with data that already exists or with a client you do not control
in lockstep: the keys inside a JSONB column, the string a status enum writes into a column and onto the
wire, the `code` and `reason` a screen branches on. A rename of any of them **compiles, passes every
round-trip test** (new code writes and reads its own shape) and breaks every old row, every `CHECK`
or every deployed client. This skill turns each of them into a file or a registry that a build compares
by exact equality, so that changing one is a visible decision (editing a pinned file), not a refactor.

The general case: **any format that must stay readable by a reader you do not ship in lockstep** — a
server's future self reading old rows, another process, or the *same app on a device the user has not
updated or has just updated*. Locks 1–5 below are the Ktor + Postgres variant; a client-only app with no
server needs the [local-key variant](#local-key-variant-client-only-no-server).

## The five locks

| # | Surface | The pinned artefact | Compared with | Mine it stops |
|---|---------|---------------------|---------------|---------------|
| 1 | JSONB columns | `pm-golden/<table>.<col>[.<variant>[.<label>]].json`, hand-written | `*Pm` serializer: decode + re-encode == same tree | renamed field makes old rows unreadable |
| 2 | JSONB registry | `STORED_FORMATS: Map<column, KSerializer>` | `information_schema` jsonb columns; serializer descriptor variants | new column / new variant without a sample |
| 3 | Enum values on the wire | `wire-vocabulary.txt` (`Enum: A, B, C`) | reflection over the enums `api:mapping` imports | renamed constant changes wire + column + `CHECK` together |
| 4 | Stored vocabularies | `VOCABULARY: Map<table.column, Set<String>>` | `pg_get_constraintdef` of every list-`CHECK` and dictionary domain | value added to an enum, forgotten in the schema (fails on a live write) |
| 5 | Error codes and reasons | `ApiErrorCodes`, `ValidationReasons` in `api:contract` | source scans of transport and UI | a literal code; a screen that branches on `message` |

## Local-key variant (client-only, no server)

An offline app with an embedded Room/SQLite database and a Preferences/DataStore file has no wire and one
device — and still has the same contract. The reader is the **next launch after an update**: the string
a Room enum column (or a backup file) holds and a preference key name were written by the old build.
*Mine:* a build renames or removes a persisted enum key or a preference key; the next run on the same
device silently loses the setting (the key is now a different address), or reads a stored value that
maps to no constant (crash on `valueOf`, or a quiet fallback that rewrites the row). Same defect class
as a server reading an old client's payload, with "future app launch" in place of "another process".
It needs none of `exposed-postgres` / `ktor-api-contract` — only a JVM test source set and
[`architecture-fitness-tests`](../architecture-fitness-tests/SKILL.md).

- ❌ **Store an explicit `val key: String` per constant, not `.name`** (lock 3 pins `.name` instead):
  a rename stays a refactor, the key is the contract. Pin every `Enum.CONSTANT=key` of every keyed domain enum in a
  flat `enum-keys.txt`, found by reflection (an enum with `key` not in the file is red). **Append-only:**
  a removed or changed line is red forever; a new line is a conscious addition, with a migration or
  format version if old data needs it. Keep a retired constant (deprecated) rather than deleting it.
- ❌ **Never let a settings-store key change silently.** Scan the declarations
  (`stringPreferencesKey("…")` and siblings) and compare `file:key` with a pinned list by equality; a
  key passed as a non-literal fails the scan's own sample. A rename lands only together with code that
  reads the old key once and moves the value. Floor guards as below; self-test that removal *and* change are red.

Evidence: an offline Android/KMP app (Room, DataStore, no server) pins ~70 enum keys in `enum-keys.txt`
(`EnumKeysRatchetTest`, delete/rename forbidden forever) and its settings-store key set (`StableKeysTest`).

## Hard rules

- ❌ **Never regenerate or "fix" a golden sample to make the test green.** Samples are written by hand
  and only ever **added**. Editing one is the admission that existing rows no longer read — a decision
  (migration or backfill, see [`pre-deploy-schema-policy`](../pre-deploy-schema-policy/SKILL.md)), never
  a test chore. A test that writes its own sample is green by construction. *Lock:* there is no
  "if the file is missing, create it" branch in the test; review rule on any diff touching `pm-golden/`.
- ❌ **Never accept a JSONB column, or a sealed variant, without a sample in the same commit.** Registry
  keys must equal the live schema's jsonb columns; sample names must equal the serializer descriptor's
  variants (list columns: the element's variants); a stranger file is red. *Mine:* a new variant whose
  rows are written for months before anyone asks whether the shape is the one everybody meant.
- ❌ **Never compare strings; compare trees.** `decode(sample)` then `encode` must give the same
  `JsonElement`: an extra key the class drops, a missing key it re-adds, a renamed key, a number written
  differently are all red — in both directions. Use the **same `Json` instance** the repositories use.
- ❌ **Never leave a key SQL reads unpinned.** A generated column, an index, a `CHECK` or a `->>` that
  reads a key makes that key a column-level contract (`spec ->> 'weight'`, `assignment ->> 'type'`). List
  them in `SQL_READ_KEYS`; each sample of the column (or variant) must carry them. *Mine:* a rename that
  decodes fine and silently nulls a generated column.
- ❌ **Never extend a stored shape with a plain default.** A new field gets a default on read **and**
  `@EncodeDefault(NEVER)` when its empty value is not written, so the old sample re-encodes to the same
  tree; the extension earns a **second labelled sample** of the same variant
  (`...each.priceBySeat.json`), the old one untouched. Before the first real row a field may be
  *required* (no default): a missing key is then red, not silently filled.
- ❌ **Never let a Kotlin enum rename be a refactor.** Mapping writes `.name` and reads `valueOf`, so one
  constant is the wire value, the column value and the `CHECK` list. `wire-vocabulary.txt` is built from
  the live classes; a mismatch prints the actual text to paste **if the change is intended** — editing
  the file is the decision. A stored name that is *not* the constant's name (a `code` property) is
  compared by that property in `VocabularyTest`.
- ❌ **Never keep a list of allowed values in the schema without its Kotlin twin.** Every `= ANY (ARRAY[…])`,
  `<@ ARRAY[…]`, one-value `CHECK` and dictionary domain is in `VOCABULARY`, key set compared by equality;
  every text column *named like a classifier* (`kind`, `status`, `reason`, …) has a list, a domain, or an
  entry in `KNOWN_FREE_TEXT_KINDS: Map<column, reason>` (ratchet: exact equality, new = decision).
- ❌ **Never write an error code as a literal.** `ApiErrorDto(ApiErrorCodes.X, …)` only; reasons are
  `ValidationReasons` constants; the domain-side reason is a closed enum translated by one exhaustive
  `when` (no `else`), so a reason without a wire name does not compile. *Lock:* `ErrorCodeLiteralTest`.
- ❌ **Never let a screen read `message`.** `message` is for logs; a server phrase edited for a log line must
  not change what a user sees. A screen branches on `code` + `details.reason`. *Lock:* `ErrorReasonTest`,
  `KNOWN_MESSAGE_READERS` empty, compared by equality.
- ✅ **Floor guards** on every source scan and reflection (`live.size > N`, `sources.size > N`, `files.isNotEmpty()`):
  a moved directory must not turn a lock into a vacuous pass.
- ✅ **Prove each lock red once** (rename a field; add a temporary enum value; a literal code) and record it
  in the plan; the first honest run is evidence of nothing ([`kotlin-testing-strategy`](../kotlin-testing-strategy/SKILL.md)).
- ✅ **Pair the lock with its inverse** where one exists: the matching sample for a refused shape, the
  honest request next to the forged one ([`architecture-fitness-tests`](../architecture-fitness-tests/SKILL.md)).

## Where each lock lives

```
domain            enums, sealed types, closed DomainError reason enum
api:contract      ApiErrorCodes, ValidationReasons            (read by server AND client)
api:mapping       .name / valueOf  -> its imports ARE the wire vocabulary
server:infra      *Pm, PmJson, pm-golden/, StoredFormatTest, VocabularyTest
server:transport  wire-vocabulary.txt, WireVocabularyTest, ErrorCodeLiteralTest, reason.wireName()
features (UI)     ErrorReasonTest
client-only       domain enums with `key`; enum-keys.txt + EnumKeysRatchetTest, StableKeysTest (JVM tests)
```

## Templates

| File | What |
|------|------|
| [`templates/infra/ExamplePm.kt`](templates/infra/ExamplePm.kt) | `PmJson`, a plain Pm, a sealed Pm with an `@EncodeDefault(NEVER)` extension |
| [`templates/test/StoredFormatTest.kt`](templates/test/StoredFormatTest.kt) | registry, variants, round trip, SQL-read keys |
| [`templates/resources/pm-golden/`](templates/resources/pm-golden) | four sample shapes incl. a labelled extension |
| [`templates/test/WireVocabularyTest.kt`](templates/test/WireVocabularyTest.kt) + [`templates/resources/wire-vocabulary.txt`](templates/resources/wire-vocabulary.txt) | reflection over mapping imports |
| [`templates/test/VocabularyTest.kt`](templates/test/VocabularyTest.kt) | `pg_constraint` lists vs Kotlin names; classifier columns |
| [`templates/contract/ApiErrorCodes.kt`](templates/contract/ApiErrorCodes.kt) | codes, reasons, `details` keys |
| [`templates/transport/ReasonWireName.kt`](templates/transport/ReasonWireName.kt) | domain reason enum -> wire name, exhaustive |
| [`templates/test/ErrorCodeLiteralTest.kt`](templates/test/ErrorCodeLiteralTest.kt), [`ErrorReasonTest.kt`](templates/test/ErrorReasonTest.kt) | source scans |

## References (load on demand)

- [`references/stored-format.md`](references/stored-format.md) — samples: naming, authoring, extension, tolerant read, limits, red proofs.
- [`references/wire-vocabulary.md`](references/wire-vocabulary.md) — enum vocabulary, stored names and `CHECK`s, error codes, reasons, the decision flow when a line must change.

## Variants / open decisions

- **Nested variants** (a sealed model inside a sealed model) are covered only through the parent's
  sample unless you add a rule; name the uncovered ones in the plan rather than pretending.
- **Samples as a migration oracle**: when a deliberate incompatible change comes, keep the old sample,
  add the new one under a label, and make the reader accept both — the old sample is then the test of the
  compatibility code.
- **Generated wire vocabulary** is a *pin*, not a schema: if you ship an OpenAPI/JSON-Schema artefact,
  compare against that instead and keep this lock for the stored half.
- **Sealed DTO discriminators** are a wire lock of the same kind (`@SerialName` snake_case) — covered by
  contract conventions in `architecture-fitness-tests`.

## Related

- [`exposed-postgres`](../exposed-postgres/references/persistence-models.md) — `*Pm` rules.
- [`ktor-api-contract`](../ktor-api-contract/references/error-format.md) — DTO policy, error format, `ValidationReasons`.
- [`architecture-fitness-tests`](../architecture-fitness-tests/references/wire-vocabulary.md) — the short wire-vocabulary sibling, ratchets, schema baseline, vacuous-pass guards.
- [`pre-deploy-schema-policy`](../pre-deploy-schema-policy/SKILL.md) — what to do when a stored shape really must change; its schema fingerprint does **not** cover JSONB shapes, these locks do.
- [`kotlin-testing-strategy`](../kotlin-testing-strategy/references/red-on-broken.md) — red-on-broken.
- [`room-local-persistence`](../room-local-persistence/SKILL.md) — embedded-DB migrations and schema freeze; these locks cover the stored *values*.
- [`ktor-backend`](../ktor-backend/references/error-handling.md) — error mapping.

## Apply this skill

Step by step -> [`USAGE.md`](USAGE.md). Verify -> [`checklists/format-locks-checklist.md`](checklists/format-locks-checklist.md).
