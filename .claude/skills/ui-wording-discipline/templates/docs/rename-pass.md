---
status: draft
stage: x.1
---

# x.1 — One word per concept: <concept>

> The rename's lock first, then the one wording function, then every reader moved, then the old keys
> deleted. Production behaviour does not change; only words and where they come from.

## Inputs

- Word list rows for <concept> (`docs/40-frontend/ui-words.md` §1) — final words, all locales.
- Inventory of x.0 (below) — every reader of every old key.

## Inventory (x.0): file:line → key → what it draws → becomes

Separate **string readers** (they change) from code that reads only the *value* (the enum) — that
code does not change and does not belong here.

| # | File:line | Old key | Draws | Becomes |
|---|---|---|---|---|
| 1 | `settings/WorkspaceSettingsScreen.kt:120` | `settings_review_mode` | title "How work is accepted" | `ApprovalModeWording.title()` |
| 2 | `items/ItemForm.kt:88` | `item_review_advisory` | chip "AI advises, a person decides" | `ApprovalModePicker` → `full(mode)` |
| … | | | | |

## Work

1. Write `OneWordPerConceptTest` (synonyms, removed keys, owner-only readers, duplicate values, guard).
   Run on untouched code. Record the failures below.
2. Prove the readers checks red by planting a read of the new title key in an unrelated screen;
   record file:line; revert.
3. Add the new key family to every locale; write `ApprovalModeWording` and its unit test
   (`rowParts` for every layer, every mode).
4. Move every inventory row; close it in the table ("was → became").
5. Delete the old keys from every locale; update the word list's "do not write".
6. Gate green. `KNOWN_LATER` empty, or each key with the stage that replaces it.

## Executor notes

### Red on the old code (commit `<sha>`)

- tests run / failed: `<n> / <m>`
- synonyms: `<count>` values — `<key>: <value>` …
- removed keys still present: `<count>` per locale
- duplicated values of the one set: `<count>`
- title key missing: yes
- readers checks: green by construction; planted read in `<file>` → red at lines `<a>, <b>`; reverted

### Inventory closed

| Was | Became |
|---|---|
| | |

### Manual check

Set <concept> from each place that sets it; read it in each place that shows it — in both locales.
