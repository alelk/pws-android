# UI Wording Checklist

## Word list

- [ ] `docs/40-frontend/ui-words.md` (or equivalent) exists and is `stable`
- [ ] Every concept row has "write" **and** "do not write"; audiences named
- [ ] Voice section: one address form per locale, impersonal before sign-in, names without agreement, separator
- [ ] Formats section names the formatter file for each value kind
- [ ] "How to write a new string" protocol present; enforcement section names the tests and the unchecked locales
- [ ] The address-form choice is recorded in an ADR with the rejected alternatives

## Shared concepts

- [ ] Every concept shown on 2+ screens has one wording function; it is the only reader of its key family
- [ ] The wording function covers title, full, short, hint, inherited row value; `when` without `else`
- [ ] Key choice is pure (`rowParts`) and unit-tested for every value × layer
- [ ] One picker component sets the concept; screens do not rebuild it
- [ ] A restricted audience sees a fact, not the setting's title
- [ ] If the concept has a meaning colour, word and tone come from the same pure selector

## Locks

- [ ] `OneWordPerConceptTest`: synonyms, `KNOWN_LATER` ratchet, removed keys in every locale, owner-only readers, one-set values, guard
- [ ] `VoiceRulesTest`: universal rules (plurals, digit dates, stubs) + per-locale grammar + audience-scoped forbidden words with floors
- [ ] `FormattingRulesTest`: pad / digits / sign outside the allowed files (`Map<file, reason>`)
- [ ] `UndoWordsTest` (if the product has undo capsules); `EmptyFieldRowsTest` (if forms have optional fields)
- [ ] `ResourceKeysTest` (locale parity, no symbol glyphs) and `ErrorReasonTest` (no screen reads `message`) present
- [ ] Every `KNOWN_*` is a map with reasons, compared by exact equality, shrinking
- [ ] Every scan has a floor (values, sources, prefix matches, wording calls)
- [ ] All tests run inside the one mandatory build gate

## A rename pass

- [ ] Inventory "file:line → key → draws → becomes" written before the first edit; value readers separated from string readers
- [ ] `OneWordPerConceptTest` written first, run on the old commit; failures recorded with counts
- [ ] Readers checks proven red by a planted second reader (file:line recorded, reverted)
- [ ] Every inventory row closed "was → became"
- [ ] Old keys deleted from every locale in the same commit; word list's "do not write" updated
- [ ] Manual walk: set the concept from every place, read it in every place, every locale

## A new string (per PR)

- [ ] Word taken from the word list (or added there first)
- [ ] Voice of its audience; no admin words for a restricted audience
- [ ] Name in base form, nothing agreeing with it
- [ ] Counts via plurals; dates/amounts passed in formatted
- [ ] All locales in this commit; no glyphs in strings
