# Usage — UI Wording Discipline

Three entry points: **setting up** the discipline in a product, **a rename pass**, and **writing a
new string**. The rules are stack-neutral; the templates are Kotest scans over Compose Multiplatform
resources — for other stacks see [`references/other-stacks.md`](references/other-stacks.md).

## 1. Set up (once per product)

1. **Audit what is there.** Read every value of every locale once, top to bottom (not by diff).
   Count: address forms, names of each status/setting, numbers outside plurals, hand-built dates,
   admin words in restricted audiences' strings, stubs. These counts are the step's evidence.
2. **Decide the voice** — address form, before-sign-in form, separator, the assistant's name — in an
   decision record with the alternatives you rejected ([`references/voice-and-names.md`](references/voice-and-names.md)).
3. **Write the word list** from [`templates/docs/ui-words.md`](templates/docs/ui-words.md): one row
   per concept with "write" and "do not write", the audiences, the formats, the protocol
   ([`references/word-list.md`](references/word-list.md)).
4. **Add the shared reader** [`StringResources.kt`](templates/compose/conventions/StringResources.kt)
   to the UI module's `jvmTest`, then the tests, each with today's violations as its `KNOWN_*` map
   (key → reason):
   - [`VoiceRulesTest.kt`](templates/compose/conventions/VoiceRulesTest.kt) — universal rules, the
     grammar of each checked locale, audience prefixes with floors;
   - [`FormattingRulesTest.kt`](templates/compose/conventions/FormattingRulesTest.kt) — after moving
     every format into one file per kind ([`references/formats.md`](references/formats.md));
   - [`UndoWordsTest.kt`](templates/compose/conventions/UndoWordsTest.kt) if the product has undo
     capsules;
   - `ResourceKeysTest` from [`architecture-fitness-tests`](../architecture-fitness-tests/templates/features/ResourceKeysTest.kt)
     if parity is not yet checked.
5. **Rewrite the strings** of every locale in one pass, emptying the `KNOWN_*` maps; whatever stays
   carries its reason or its stage.
6. Gate green; the maps only shrink from here.

## 2. A rename pass (the mine)

Use when a concept has more than one name, or several key sets, or a designer pass renames it.

1. **Inventory (docs-only stage):** every reader of every old key as
   `file:line → key → draws`; separate string readers from value readers. Template:
   [`templates/docs/rename-pass.md`](templates/docs/rename-pass.md).
2. **Final words in the word list first** — every locale, full/short/hint/inherited forms, the
   restricted audience's fact form, the "do not write" list.
3. **Lock first:** copy [`OneWordPerConceptTest.kt`](templates/compose/conventions/OneWordPerConceptTest.kt);
   fill `SYNONYMS` from "do not write", `REMOVED_KEYS` from the inventory, `OWNERS` with the future
   wording file, `ONE_SET_VALUES` with the new values. Run on untouched code; record the failures with
   counts. Plant a second reader to prove the readers check red; revert
   ([`references/one-concept-one-function.md`](references/one-concept-one-function.md),
   [`the-mine-and-locks`](../the-mine-and-locks/SKILL.md)).
4. **Build the wording function** from [`ApprovalModeWording.kt`](templates/compose/ApprovalModeWording.kt)
   and one picker; unit-test the pure key choice for every value × layer.
5. **Move every reader**, closing the inventory row by row.
6. **Delete the old keys** from every locale in the same commit.
7. Gate green; `KNOWN_LATER` empty or staged.
8. **Manual walk** in every locale: set from every place, read in every place. Re-render the gallery
   frames whose strings changed (line breaks move).

## 3. A new string (every feature)

Follow the word list's protocol (§4 of the template): audience → word from the list (or add it) →
name in base form → plurals and formatted values → every locale in this commit → shared concepts
through their wording function. The tests catch most mistakes; the word list catches the rest at
review.

## 4. Verify

[`checklists/wording-checklist.md`](checklists/wording-checklist.md).
