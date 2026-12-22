# Usage - Format Locks

Order matters: write each lock **before** the change it protects, and see it red once.

## 0. Plan

- List the surfaces that need a lock *today*: jsonb columns (count them from `information_schema`), enums
  mapped onto the wire, list-`CHECK`s and dictionary domains, error codes/reasons, outbox event payloads.
- Decide the stored-side policy: required fields before the first real row, default + `@EncodeDefault(NEVER)`
  after. Decide where the samples live (`server/infra/src/test/resources/pm-golden/`).
- Write the plan rule: **samples are append-only; editing one is a decision with a migration or reset**.

## 1. Stored format (`server:infra`, needs Testcontainers + migrations)

1. One shared `PmJson` ([`templates/infra/ExamplePm.kt`](templates/infra/ExamplePm.kt)) used by every table object.
2. Copy [`templates/test/StoredFormatTest.kt`](templates/test/StoredFormatTest.kt); fill `STORED_FORMATS` from the
   catalogue query, `SQL_READ_KEYS` from the generated columns/indexes/`CHECK`s that read inside JSON
   (`grep -n "->>" migrations`).
3. Hand-write one sample per column/variant ([`templates/resources/pm-golden/`](templates/resources/pm-golden)). Run.
4. Rename one field, see the file named, revert. Record it in the plan.
5. From now on: new jsonb column / variant / extension = sample in the same commit.

## 2. Wire vocabulary (`server:transport`)

1. [`templates/test/WireVocabularyTest.kt`](templates/test/WireVocabularyTest.kt) with your mapping path and
   domain package; run once red, paste the printed Actual into `src/test/resources/wire-vocabulary.txt`.
2. Raise the floor guard to ~80% of the line count. Add a temporary enum value to see it red; revert.

## 3. Stored names (`server:infra`)

1. [`templates/test/VocabularyTest.kt`](templates/test/VocabularyTest.kt): run it with an empty `VOCABULARY`; the
   failure lists the columns found — fill the map, then the classifier-column list (`KNOWN_FREE_TEXT_KINDS`
   with a reason each).
2. Add a temporary value to an enum; see red; revert.

## 4. Codes and reasons

1. `ApiErrorCodes` / `ValidationReasons` in `api:contract` ([`templates/contract/ApiErrorCodes.kt`](templates/contract/ApiErrorCodes.kt));
   replace every literal in the transport and client; the closed domain reason enum + [`ReasonWireName.kt`](templates/transport/ReasonWireName.kt).
2. [`ErrorCodeLiteralTest`](templates/test/ErrorCodeLiteralTest.kt) in transport, [`ErrorReasonTest`](templates/test/ErrorReasonTest.kt)
   in the UI module. Prove each red with a temporary literal / `info.message.contains(...)`.
3. Screens that told refusals apart by `message` now read `reason`; their view-model tests give a random message.

## 5. Gate

All of it runs in the normal build (`./gradlew build`); the Testcontainers ones with the infra tests. Add the
five test names to the fitness catalogue of [`architecture-fitness-tests`](../architecture-fitness-tests/SKILL.md).
