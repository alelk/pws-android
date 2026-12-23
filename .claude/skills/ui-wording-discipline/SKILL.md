---
name: ui-wording-discipline
description: >-
  Use when a product's on-screen words drift — one concept named differently on different screens, a rename pass across many screens and 2+ locales, a mixed formal/informal voice, "1 items", hand-built dates, admin jargon shown to a novice or dependant audience, "coming soon" stubs. Stack-neutral rules with build-time locks: a word list in the docs (concept / write / do not write, per audience), one voice per locale, names that need no grammatical agreement, every counted noun a plural resource, every date/duration/sign from one formatter, one concept = one wording function that alone reads its key family, closed synonym and removed-key lists scanned in resources, KNOWN_* ratchets by exact equality, vacuity floors, red on the commit before the rename. The mine: a word changed in three places of four. Templates: Kotest scans over Compose Multiplatform / Android strings.xml (OneWordPerConceptTest, VoiceRulesTest, FormattingRulesTest, UndoWordsTest); notes for i18next/ICU JSON, Apple String Catalogs, gettext.
metadata:
  version: "1.0.0"
  requires: "architecture-fitness-tests"
  project-types: "any-product-with-a-ui, compose-multiplatform, android, web-spa, ios"
---

# UI Wording Discipline

## The idea

**Words on a screen are an interface, and an interface has a contract.** Strings are written one at
a time, each by someone copying the nearest example; review reads a diff, never the whole product.
So the product ends up with six names for one status, fifty strings in the wrong register, and
"1 tasks" — every one of them "allowed", none of them caught. The fix is the same as for code:
**one source per concept, a written vocabulary, and the build refusing what the vocabulary
forbids.** A rule about words that is not a scan is a wish.

```
docs/ui-words.md          concept │ write │ do not write │ audience     ← the vocabulary (humans)
   │                                         │
   │ "do not write" column ──────────────────┴──▶ closed lists in the tests (the build)
   ▼
wording function per shared concept ──▶ the only reader of its key family
formatter per value kind              ──▶ the only place a date / duration / sign is assembled
resources (every locale)              ──▶ voice, plural, synonym, removed-key scans + floors
```

| Term | Meaning |
|---|---|
| **concept** | one thing the user must recognise everywhere (a status, a setting, an action) |
| **wording function** | the single owner of a concept's words: title, values, short forms, hints, "inherited" phrasing |
| **key family** | the resource keys of one concept (`approval_who_*`); read only by its wording function |
| **synonym** | a word the word list says *not* to write for a concept; a closed list in a test |
| **removed key** | a key of an old naming that must be gone from every locale after a rename |
| **voice** | address form, register, how names and numbers sit in a sentence — per locale |

## The mine

**A word changed in three places out of four.** A rename passes through thousands of strings and
dozens of screens; the build stays green because the old key still exists, the old string still
renders, and every voice rule is satisfied — both words are allowed. The only person who notices is
the user who reads "Who checks" on one screen and "Who approves" on the next: exactly the person the
rename was for. *Why we are blind:* resource parity and voice tests check strings one at a time;
nothing checks **where a word may come from**. *Lock:* `OneWordPerConceptTest`, written first and
proven red on the commit before the rename (→ [`the-mine-and-locks`](../the-mine-and-locks/SKILL.md)).

## Hard rules

- ❌ **Never write a string that is not in the word list.** A concept missing from
  `docs/ui-words.md` is added there first (concept / write / do not write / who reads it), then the
  string. The "do not write" column feeds the closed synonym lists of the tests.
  *Defect:* one status named six ways, "AI" and its local acronym side by side.
  → [`references/word-list.md`](references/word-list.md)
- ❌ **A concept shown on two or more screens has exactly one wording function**, and only that file
  reads its key family. Title, full value, short value, one-line hint and "inherited" phrasing all
  come from it. *Lock:* the readers check of `OneWordPerConceptTest` (any second reader is red with
  file:line). → [`references/one-concept-one-function.md`](references/one-concept-one-function.md)
- ❌ **A rename deletes the old keys from every locale** and lists them as removed patterns; the
  closed synonym list is scanned in resource *values*; a value of the one set is never written again
  under another key. *Lock:* `OneWordPerConceptTest` (removed keys, synonyms, duplicate values).
- ❌ **Never assert absence without a floor.** A renamed folder, file or key empties every scan into
  green. Each scan counts first: resources ≥ N values, sources ≥ M files, the concept's title key
  exists, the wording function is called from ≥ K places. *Lock:* the guard test in every template.
- ❌ **Exceptions are a ratchet, not a comment** (*defect:* a listed exception outlives its fix and hides the next). `KNOWN_*` is a `Map<key, reason>` compared with the
  facts **by exact equality** — red on a new violation *and* on a fixed one still listed; it only
  shrinks ([`architecture-fitness-tests`](../architecture-fitness-tests/SKILL.md)).
- ❌ **One voice per locale.** One address form for every signed-in reader (pick it once, record it as a decision);
  impersonal forms before the reader is known (sign-in, sign-up, password, e-mails). No polite
  filler ("please"). Voice rules are regexes over the locale's values. *Lock:* `VoiceRulesTest`.
  *Defect:* fifty strings in the wrong register passed review unnoticed.
- ❌ **A sentence with a name is correct for every name without an edit.** Names appear only in the
  base (nominative) form, never beside a verb or possessive that must agree with the person's
  gender or case; use present tense or verbless phrases and a separator ("Report · Sam").
  *Lock:* a "past tense after a placeholder" rule per gendered locale in `VoiceRulesTest`.
- ❌ **Every number next to a word is a plural resource.** `%1$d items` outside a plural block is a
  defect in every language with plural forms; only invariant units may follow a bare number
  ("of", "min"). *Lock:* plural rule in `VoiceRulesTest`.
- ❌ **A date, time, duration, time zone or signed amount is assembled in one formatter per kind.**
  Shape selection ("today / tomorrow / 24 Sep / 24 Sep 2025") is a pure function tested without UI;
  screens never pad, glue or sign numbers. Signed amounts use the real minus (U+2212).
  *Lock:* `FormattingRulesTest` (hand-assembly patterns outside the allowed files).
  → [`references/formats.md`](references/formats.md)
- ❌ **An audience sees only its own words.** A dependant, novice or shared-screen audience never
  sees admin vocabulary (assignee, mode, policy, "decision"); where an admin sees a *setting*, it
  sees a *fact* ("Checked by AI, then a person" — not "Who checks: AI advises"). *Defect:* a novice reading "assignee" or "mode". *Lock:* a
  key-prefix-scoped forbidden-words rule with its own floor.
- ✅ **An inherited value names its source and its value**: "Same as workspace · AI advises", never
  a bare "Default" (*defect:* the reader cannot tell what will happen). *Lock:* unit test of the wording function's `inherited` form.
- ❌ **No stubs for features that do not exist** ("coming soon", "will open later"). No feature, no
  string. *Defect:* a promise the product breaks; *lock:* forbidden-phrase scan with a floor.
- ✅ **State is in words, not only colour** ("In review", "running 12 min", "Approved · 11:05"). *Defect:* colour-only state is lost on a grey screen or a reader.
- ❌ **A screen never branches on, or shows, a server's message text** — it reads a code or reason
  constant ([`ktor-api-contract`](../ktor-api-contract/SKILL.md), `ErrorReasonTest`). *Defect:* a reworded server message breaks a screen.
- ✅ **Every locale in the same commit**; key parity is a test (*defect:* a missing key shows raw in one locale) (`ResourceKeysTest` in
  [`architecture-fitness-tests`](../architecture-fitness-tests/templates/features/ResourceKeysTest.kt)).
  Voice rules are written per locale; a locale without rules is stated as unchecked, not assumed fine.

UX rules that are about words on controls (verb + result on buttons, empty state = one sentence +
one button, undo message never repeats the undo button, empty optional field is a "+ field" chip,
not a "No project" row, summary sentence before a multi-field form) are listed with their locks in
[`references/ux-wording-rules.md`](references/ux-wording-rules.md).

## Templates

| File | What |
|------|------|
| [`templates/docs/ui-words.md`](templates/docs/ui-words.md) | the word list: concepts, voice, formats, "how to write a new string" |
| [`templates/docs/rename-pass.md`](templates/docs/rename-pass.md) | a rename stage: inventory "file:line → key → draws → becomes", red-on-old-commit notes |
| [`templates/compose/ApprovalModeWording.kt`](templates/compose/ApprovalModeWording.kt) | a wording function: full / short / hint / inherited, pure `rowParts` + composable wrappers |
| [`templates/compose/conventions/StringResources.kt`](templates/compose/conventions/StringResources.kt) | shared reader: `<string>` + `<plurals><item>` values, sources, readers of a key pattern |
| [`templates/compose/conventions/OneWordPerConceptTest.kt`](templates/compose/conventions/OneWordPerConceptTest.kt) | the mine's lock: synonyms, removed keys, owner-only readers, duplicate values, floors |
| [`templates/compose/conventions/VoiceRulesTest.kt`](templates/compose/conventions/VoiceRulesTest.kt) | universal + per-locale voice rules, audience-scoped forbidden words, `KNOWN_EXCEPTIONS` |
| [`templates/compose/conventions/FormattingRulesTest.kt`](templates/compose/conventions/FormattingRulesTest.kt) | hand-built dates / padding / signs outside the formatter files |
| [`templates/compose/conventions/UndoWordsTest.kt`](templates/compose/conventions/UndoWordsTest.kt) | an undo message never repeats its button's word, per locale |

## References (load on demand)

- [`references/word-list.md`](references/word-list.md) — the vocabulary doc, its columns, code names vs screen words, audiences, how it feeds the tests.
- [`references/one-concept-one-function.md`](references/one-concept-one-function.md) — the mine, the wording function's shape, the five checks, the rename pass, red proof.
- [`references/voice-and-names.md`](references/voice-and-names.md) — address form, names without agreement, plurals, audiences, rule patterns per language.
- [`references/formats.md`](references/formats.md) — one formatter per kind, shape functions, the hand-assembly scan.
- [`references/ux-wording-rules.md`](references/ux-wording-rules.md) — UX rules about words on controls, each with its test.
- [`references/other-stacks.md`](references/other-stacks.md) — the same checks over Android XML, i18next/ICU JSON, Apple String Catalogs, gettext; readers in TS/Swift.

## Variants / open decisions

- **Address form** (informal to all / formal to all / impersonal everywhere) is a product decision;
  splitting by role doubles shared screens (errors, threads, notifications) and is how a formal
  "your answer" reached a dependant user. Decide once, in a decision record.
- **Declined name forms** (a per-person field for cases/gender) make richer sentences possible;
  until then, the agreement-free sentence is the rule.
- **Separator** ("·", "—", ":") — pick one per product and use it in the word list.
- **Which locales carry voice rules.** The reference project checks only the non-default locale;
  the default follows meanings unchecked. Say so in the word list.
- **Where wording functions live** (an `object` per concept next to its components vs a
  `wording/` package) — either, as long as the readers check names the file.

## Related

- [`architecture-fitness-tests`](../architecture-fitness-tests/SKILL.md) — source/resource scans, ratchets, vacuity guards; `ResourceKeysTest` (parity, no `So` glyphs).
- [`the-mine-and-locks`](../the-mine-and-locks/SKILL.md) — writing the rename's lock first and proving it red.
- [`compose-multiplatform-ui`](../compose-multiplatform-ui/SKILL.md) — resources i18n, language order; [`compose-design-system`](../compose-design-system/SKILL.md) — meaning colours chosen by one pure selector (word and colour from the same function).
- [`ktor-api-contract`](../ktor-api-contract/SKILL.md) — error codes and reasons as constants; screens never read `message`.
- [`doc-first-agentic-workflow`](../doc-first-agentic-workflow/SKILL.md) — the word list is a `stable` doc; a rename is a step with an inventory stage.

## Apply this skill

Step-by-step → [`USAGE.md`](USAGE.md).

## Verify

Walk through [`checklists/wording-checklist.md`](checklists/wording-checklist.md).

## Evidence

family-planner: ADR 0058 (step 63 — register, vocabulary, plurals, formats found by a review,
`VoiceRulesTest`, `FormattingRulesTest`); step 79 mine "one concept, two words" — the review setting
had four titles and three value sets; `OneWordPerConceptTest` red on the commit before the rename
(8 tests, 5 failed: 15 synonym values, 34 old keys per locale, 7 duplicated values, title key
missing), `ReviewModeWording` the only reader of `review_who_*`; `UndoWordsTest` (step 65, a doubled
"Undo"), `EmptyFieldRowsTest` (79.6), `ErrorReasonTest` (76).
