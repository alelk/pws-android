# Stored format: golden samples for JSONB

## The mine

History is immutable, so a JSONB column holds payloads written by **old** code forever. A `*Pm` class
is the only description of those rows, and a Kotlin rename edits it with an IDE refactor: the compiler is
happy, every repository test (which writes with the new class and reads with the new class) is green, and
the first real row written before the rename no longer decodes. The same applies to a new column that
nobody thought of as a format, and to a new sealed variant whose first rows are written before anyone
asks whether the shape is the intended one.

## Layout and naming

```
server/infra/src/test/resources/pm-golden/
  <table>.<column>.json                      a plain model, or a list of strings
  <table>.<column>.<variant>.json            one per sealed variant, <variant> = the @SerialName
  <table>.<column>.<variant>.<label>.json    a second sample of the SAME variant (after an extension)
```

- A list column (`ListSerializer(XPm)`) follows its element: plain element -> one sample, sealed element
  -> one per variant. A list of strings or ids is a plain shape.
- The variant name is the serial name from the descriptor (`single`, `MemberJoined` - whatever the
  `@SerialName` says, case included); a mismatch is red from both sides (missing sample, stranger file).
- A model shared by several columns (a reusable "blank" used by three tables) needs one sample **per
  column**: the column is the unit that has rows.
- Consequence of the scheme: a column **without** variants cannot carry a labelled sample (the label
  would be read as a variant). Put the second shape on a sealed variant or extend the naming rule in
  `columnAndVariant()` deliberately.

## What the four tests prove

| Test | Fails when |
|------|-----------|
| registry keys == `information_schema` jsonb columns | a jsonb column is added/dropped without a registry entry; the registry names a vanished column |
| samples per column == descriptor variants | a new sealed variant has no sample; a sample is a stranger (renamed variant, typo) |
| decode(sample) re-encodes to the **same `JsonElement`** | a field is renamed (required: decode fails; defaulted: the old key is dropped and a new one appears); a field is dropped; a type or number notation changes; a default starts being written |
| SQL-read keys present in every sample of the column/variant | a key read by a generated column, index, `CHECK` or `->>` is renamed or removed |

The tree comparison, not a string comparison, is what makes formatting free (indentation, key order
in the file) while any semantic drift is red. Use the **same `Json`** as the repositories (`PmJson`);
if `encodeDefaults` or `explicitNulls` is flipped, every sample must say so — that is the lock working.

## Authoring a sample

1. Write the JSON **by hand**, from the model and the domain's real cases, not by encoding an instance
   (an encoded instance is the new shape agreeing with itself). Use realistic values: ids as the
   production id format, a negative number, an offset, an empty list in a separate variant.
2. Cover the optional/nested alternatives that have rows: in the evidence, every trigger and outcome kind
   of a nested sealed list lived inside the one `item.spec` sample.
3. Run the test; the failure names the file.
4. Prove it **red once** for the plan's record: rename one field in the working copy, see the test name the
   sample file, revert. (Evidence: `estimateMs -> estimateMillis` on a spec model failed "every sample reads and
   writes back to the same tree" with the file name; a first attempt failed earlier on an exhaustive
   `when`, which is a lock too.)
5. Bulk authoring by sub-agents is fine **without Gradle**, but the first run will correct names (a sealed
   model's single sample is `.freeform.json`, a variant spelled `Statement` not `statement`).

## Evolving a shape

| Change | What to do |
|--------|-----------|
| New optional field on rows that exist | default on read; `@EncodeDefault(NEVER)` when the empty value must not be written (so the old sample re-encodes to the same tree); add a **labelled** second sample carrying it |
| New field before the first real row | make it **required** (no default): a missing key is a red sample, not a silent fill |
| New sealed variant | new sample file in the same commit; check any `SQL_READ_KEYS` entry for it |
| New jsonb column | registry entry + sample(s) in the same commit |
| Rename, type or meaning change | a **new field** (read the old as fallback) or an explicit `v` discriminator; never edit the old sample. If old rows truly cannot be read: a decision with a migration/backfill and a reset policy ([`pre-deploy-schema-policy`](../../pre-deploy-schema-policy/SKILL.md)) |
| A value moved out of JSONB into a column (it is now filtered/summed in SQL) | the JSONB sample stays until no row can have it; the column is a schema-test matter |

A value that SQL filters, sorts or sums is a **column**; a key SQL reads inside JSONB (a generated
column, a `->>` in a `CHECK`) is the exception and must be in `SQL_READ_KEYS`. A unique index over a
JSONB expression is never an identity: use a canonical text column
([`exposed-postgres`](../../exposed-postgres/references/persistence-models.md)).

## Limits (say them in the plan)

- Nested sealed levels are covered only as deep as one sample reaches them. The evidence left
  `RecurrenceRulePm.end` variants `never`/`onDate` and one comparison kind without a sample, knowingly.
- A sample proves the shape reads and writes; it does not prove every real row is of that shape. Rows
  written by a shape that existed only on a branch are not covered; that is what the reset/backfill
  policy of the deploy is for.
- A format that is **not** JSONB (a CSV column, a text blob with a custom encoding, a file in object
  storage, an archive manifest) needs the same kind of file lock; use the same pattern with its own reader.
- A column of the outbox payload is the most expensive one to break (consumers lag): its samples are the
  per-event-class ones, one file per class.

Evidence: family-planner step 76 S5 (plan 76.6), `StoredFormatTest`, 67 -> 72 samples; step 81 labelled
sample `task_series.assignment.each.pointsBySeat.json` and `report.evidence.Erased.json`.
