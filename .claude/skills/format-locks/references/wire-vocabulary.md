# Wire vocabulary, stored names and error codes

Short sibling in [`architecture-fitness-tests/references/wire-vocabulary.md`](../../architecture-fitness-tests/references/wire-vocabulary.md);
this is the full recipe.

## The mine

`status`, `kind`, `role` travel as the Kotlin constant's name: mapping writes `.name` and reads `valueOf`,
the repository writes `.name` into a column, a `CHECK` lists the same names. **One IDE rename changes
the wire, the column value and the `CHECK` list**, and the whole suite stays green because both ends
were renamed together; deployed clients and stored rows are not. Likewise an error `code` or `reason`
typed as a string on one side drifts from the string the other side compares.

## 1. The wire vocabulary file

`wire-vocabulary.txt`, one line per enum: `Name: A, B, C` in declaration order, sorted by name, comment
lines with `#`. Built by `WireVocabularyTest` in the module that sees the mapping sources and the domain
classpath (server transport):

1. walk `api:mapping` sources; collect `import <domain package>.…` lines;
2. resolve each by reflection (`Class.forName`, nested as `Outer$Inner`, trying shorter prefixes) and keep enums;
3. render `SimpleName: values`; compare with the file by list equality;
4. on mismatch print the live text under "paste into the file **if the change is intended**".

Why imports: the mapping layer is the one place that puts enums on the wire; the set of its imports is
the set of wire enums with no registry to forget. Limits: an enum used in `api:mapping` without an
import (same package, or a fully qualified name) is invisible — keep mapping files import-style; a
floor guard (`live.size > N`) catches a moved directory. Sealed DTO discriminators are a separate
surface (`@SerialName`, contract conventions).

Changing a line is a **decision**: the same commit changes the column values and `CHECK` (and
`VocabularyTest`), and names the migration or reset (see [`pre-deploy-schema-policy`](../../pre-deploy-schema-policy/SKILL.md)). Adding a constant at
the **end** of an enum is the cheap case; reordering is harmless to the wire but shows in the file —
that is fine, the file records declaration order on purpose.

## 2. Stored names vs `CHECK` (`VocabularyTest`)

The schema's closed lists (`CHECK … = ANY (ARRAY[…])`, `<@ ARRAY[…]`, one-value `CHECK`, domain
constraints) are read from `pg_get_constraintdef` and compared, per `table.column` or `domain:<name>`,
with the Kotlin set: `entries` names, sealed `simpleName`s, a `code`/`slug` property when the stored value
is not the constant name, a `const val` set. Rules:

- Keys of `VOCABULARY` must equal the keys found in the schema (a new list without an entry is red; an
  entry for a dropped list is red).
- A domain shared by two Kotlin types is compared against **each** (the list is equal to both).
- A column whose values sit in several constraints is the union (a status in its own list and in a
  "closed marks" CHECK).
- A second test lists every text column **named like a classifier** with no list and no dictionary
  domain: it must be in `KNOWN_FREE_TEXT_KINDS: Map<column, reason>` (provider taxonomies, MIME types,
  failure text, a reason column that mirrors the wire). A new classifier column is a decision.
- First run on a mature schema may find no divergence (the evidence's 44 keys all matched) — the value
  is the future; but write it **before** adding lists, so the first missing twin is red, not found by a user.
- The regexes mirror what Postgres prints. If a new constraint syntax appears, the first test goes red
  (a column in the schema with no entry in `found`), and the regexes are extended.

## 3. Error codes and reasons

```
api:contract   object ApiErrorCodes { const val VALIDATION_ERROR = "VALIDATION_ERROR"; … }   // 18 codes in evidence
               object ValidationReasons { DETAILS_KEY = "reason"; const val X = "snake_case"; … }
domain         DomainError.ValidationError(message, reason: ValidationReason? = null)   // closed enum, no api import
transport      ValidationReason.wireName() = exhaustive when;  ApiErrorDto(ApiErrorCodes.X, …, details[reason])
client         ApiErrorInfo.reason = details["reason"];  screens branch on code + reason
```

- **Reason belongs to a code.** A reason may ride on `VALIDATION_ERROR`, `FORBIDDEN`, `CONFLICT`,
  `UNAUTHORIZED` or `INSUFFICIENT_STORAGE`; document which on the constant — the client's `when (code)` needs it.
- **Extra `details` keys** (a current version, a list of ids joined by commas — details are strings only)
  are named constants beside their reason.
- **A reason that is an oracle stays coarse**: sign-in failures and unknown tokens share one `401` with no
  reason; only a wrong *current* password inside an authenticated re-authentication may say so.
- **Distinguish by type, not by entity string**: two different `410`s were told apart by the entity name
  inside a `Gone`; a dedicated error type + its own code removed the string match. A code selected by an
  entity name is a hidden literal (an open item in the evidence).
- `ErrorCodeLiteralTest`: regex `ApiErrorDto\(\s*"` over transport sources; no exceptions list.
  `ErrorReasonTest`: `\binfo\.message\b` over UI sources, readers set empty. Acceptance by `grep` is the
  same two patterns. A UI helper that needs the contract may need its own file (a composite file may not
  see the contract module — the UI convention test went red in the evidence on the first layout).
- A view-model test constructs the refusal with a **random `message`** and a real `details.reason`: the
  screen must behave the same — that is the pair of the scan.
- Count the contract's source files in `ContractConventionsTest` when you add the file (it fails on purpose).

## When a vocabulary line must change

1. Write the decision (plan/ADR): old values, new values, who reads them (clients, rows, archives).
2. Additive: add the constant, the schema value, the line; all three in one commit.
3. Rename: add the new, read the old as fallback, backfill or reset per policy; remove the old only when no
   row or client can carry it. Archives and exports that carry wire names are a reader too.
4. Never "fix" the file by pasting the printed Actual without the other two edits.

Evidence: family-planner step 76 (A1, A2, A6, S8): `WireVocabularyTest`, `VocabularyTest`,
`ErrorCodeLiteralTest`, `ErrorReasonTest`, `ApiErrorCodes.kt`; ADR 0087, ADR 0095 (the archive speaks the wire
vocabulary, so its format is the DTO, not the `*Pm`).
