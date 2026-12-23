# Format Locks Checklist

## Stored format

- [ ] One `PmJson` for every jsonb table object; the test re-encodes with the same instance
- [ ] `STORED_FORMATS` keys == jsonb columns in `information_schema` (test, not memory)
- [ ] A hand-written sample per column and per sealed variant (list columns follow the element)
- [ ] Each sample decodes and re-encodes to the same `JsonElement`; no "write the sample if missing" branch
- [ ] `SQL_READ_KEYS` lists every key read by a generated column, index, `CHECK`, `->>`
- [ ] Extensions: default on read + `@EncodeDefault(NEVER)`; second **labelled** sample; old sample untouched
- [ ] Before the first row: stored fields required (no defaults)
- [ ] New column / variant / extension has its sample in the same commit
- [ ] Red proven once (field renamed -> sample file named); noted in the plan
- [ ] Uncovered nested levels named in the plan

## Wire vocabulary

- [ ] `wire-vocabulary.txt` built from `api:mapping` imports by reflection; floor guard; Actual printed on mismatch
- [ ] Mapping files import enums (no same-package / fully-qualified use)
- [ ] A line changes only with the column values and the `CHECK` list in the same commit
- [ ] Red proven (temporary enum value)

## Stored names

- [ ] `VOCABULARY` keys == schema list-constraint keys; sets equal to every Kotlin twin (enum names, variant names, `code`/`slug`)
- [ ] Classifier-named text columns: list, domain, or `KNOWN_FREE_TEXT_KINDS` with a reason (exact equality)
- [ ] Constraint syntaxes the regexes do not know make the first test red, not silent

## Codes and reasons

- [ ] `ApiErrorCodes` / `ValidationReasons` (and extra `details` keys) in `api:contract`; no literal anywhere else
- [ ] `ErrorCodeLiteralTest` (transport) and `ErrorReasonTest` (UI) with floor guards; known-readers set empty
- [ ] Domain reason is a closed enum; one exhaustive `when` to the wire name, no `else`
- [ ] Reason documented with the code it rides on; oracles stay coarse (no reason on sign-in failures)
- [ ] Screens branch on `code` + `reason`; view-model tests use a random `message`
- [ ] Contract source-count convention test updated with the new file
