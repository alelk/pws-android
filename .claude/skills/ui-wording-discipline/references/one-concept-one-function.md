# One concept, one wording function

## The mine

A rename passes through every locale and every screen that shows the concept. The likely defect is
**a word changed in three places of four**:

- the old key still exists, so the old screen still compiles and renders;
- resource parity is satisfied (both locales still have both keys);
- the voice rules are satisfied (both words are allowed);
- the gallery frame of the renamed screen looks right.

Nobody but the user sees "Who checks" in one form and "Who approves" in another. The root is
structural: **several key sets for one concept**, each read by its own screen. While there are three
sets, drift is a matter of time.

*Evidence:* family-planner step 79 — one setting had four titles ("How work is accepted", "Review",
"Who accepts", "Default trust level"), three value sets (`review_mode_*`, `task_review_*`,
`review_mode_short_*`) and the criterion three names. Every key existed; every string drew.

## The shape of a wording function

One file per concept, the only reader of its key family. It returns every form the product needs:

| Form | Example | Where |
|---|---|---|
| `title()` | "Who checks" | every screen that shows the setting; the add-field chip |
| `full(value)` | "AI advises, an adult decides" | the picker's row |
| `short(value)` | "AI advises" | the value of a row that opens the picker |
| `hint(value)` | one line under the full value | the picker's second line |
| `inherit(layer)` | "Same as workspace" | a row with no value of its own |
| `rowValue(own, inherited, layer)` | "Same as workspace · AI advises" | the calling row: source **and** value |
| `labelled(value)` / `meta(...)` | "Who checks · AI advises" | one-line facts in cards and lists |
| `needsX(value)`, `ORDER` | which values need a feature; picker order | logic that must agree with the words |

Rules of the shape:

- **Pure parts, thin composables.** The choice of keys (`rowParts(own, inherited, layer):
  List<StringResource>`) is a pure function tested without composition; the `@Composable` wrappers
  only resolve strings. A test can then assert "inherited from workspace, value Advisory → [inherit,
  short(Advisory)]" for every layer.
- **`when` without `else`** over the concept's enum, so a new value does not compile until it has
  words.
- **One picker.** The sheet/dialog that sets the concept is one component too; screens call it, they
  do not rebuild it.
- **A restricted audience gets facts, not the setting.** "Checked by AI, then a person" lives under
  other keys (the audience never sees the title); give those keys their own owner if they appear on
  several screens.
- The same applies to colour: when a status has a meaning colour, one pure selector returns
  **word and tone together** (`waitingTone(status, review)`), so the word and the colour cannot
  disagree ([`compose-design-system`](../../compose-design-system/SKILL.md)).

Template: [`../templates/compose/ApprovalModeWording.kt`](../templates/compose/ApprovalModeWording.kt).

## The five checks (`OneWordPerConceptTest`)

1. **Synonyms.** No value of the scanned locale contains a phrase from the closed `SYNONYMS` list
   (the word list's "do not write"). Case-insensitive substring; one-word synonyms that are also
   ordinary words ("Adult" is also an author's name in a thread) are left to the value check below.
2. **Ratchet.** `KNOWN_LATER: Map<key, stage-or-reason>` equals the set of keys still carrying a
   synonym — red on a new one and on a fixed one still listed.
3. **Removed keys.** The old key patterns (`Regex` list) are absent from **every** locale. This is what
   turns "the old screen still renders" into a red build.
4. **Owner-only readers.** For each concept, lines naming a key of its family (an import or
   `Res.string.x`) exist only in the owning file. Failure prints `file:line`.
5. **One set, one key.** A value of the canonical set ("AI advises", "No check") does not appear
   under any key outside the family — a copy under a new key is a second source.

Plus the **guard**: resources ≥ N values, sources ≥ M files, the family's title key exists, the
wording function is called from ≥ K places outside itself. Without it a moved resources folder or a
renamed key makes all five checks green by finding nothing.

## The rename pass

1. **Inventory first** (a docs-only stage): every reader of every old key, as
   `file:line → key → what it draws`. Separate *string readers* from code that only reads the
   **value** (the enum) — the latter does not change. The plan's guess at the list of readers is
   usually wrong; the inventory is the source.
2. **Lock first.** Write `OneWordPerConceptTest` against today's code and run it. Record the
   failures in the stage notes: counts of synonym values, old keys per locale, duplicated values,
   the missing title key. The two reader checks pass on old code by construction (the new family has
   no keys yet) — prove them red by planting a second reader in an unrelated file, record file:line,
   revert.
3. **Build the function and the picker**, move every reader from the inventory to it, close the
   inventory row by row ("was → became").
4. **Delete old keys** in every locale in the same commit; update the word list's "do not write".
5. Green; `KNOWN_LATER` empty or each entry with its stage.
6. **One manual check**: walk the concept through every screen in both directions (set it from each
   place, read it in each place).

Template for the stage notes: [`../templates/docs/rename-pass.md`](../templates/docs/rename-pass.md).

*Evidence:* step 79.1 notes — on the untouched commit, 8 tests, 5 failed (15 synonym values; the
ratchet expected one key, found 16; 34 old keys in each locale; 7 values duplicated across sets; the
title key not found). A planted import of the title key in an unrelated file turned the readers
check red with two line numbers.
