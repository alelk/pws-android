# The word list

The word list is the vocabulary of **what is written on the screen**. It is not the domain
glossary: the glossary names code (`Submission`, `ApprovalMode.Advisory`); the word list names what a
person reads ("report", "AI advises"). Keep them apart and link them — a code rename does not change
a screen word, and a screen rename never touches a class.

Template: [`../templates/docs/ui-words.md`](../templates/docs/ui-words.md).

## Columns

| Column | Why it exists |
|---|---|
| **Concept** | what the user must recognise as *the same thing* everywhere (a status, a setting, an action, a count) |
| **Write** | the one word or phrase, per audience if they differ; action and status separately ("In review" / "Decide") |
| **Do not write** | every synonym already seen in the product or likely to be invented; this column becomes the closed `SYNONYMS` list of a test |
| **Audience** | who reads it: everyone, admins only, the dependant / novice audience, the shared screen, before sign-in |

The "do not write" column is the valuable one. "Write" tells an author what to do once; "do not
write" lets the **build** refuse the nearest example that someone copies next month.

## Sections

1. **Concepts** — the table above. One row per concept; a concept added by a feature is added here
   *before* its strings.
2. **Voice** — address form, before-sign-in form, how names sit in a sentence, the separator,
   "no stubs", "state in words" ([`voice-and-names.md`](voice-and-names.md)).
3. **Formats** — one row per value kind (day, deadline, date range, duration, running timer, time
   zone, signed amount, counters), "write" / "not like this", and the file that formats it
   ([`formats.md`](formats.md)).
4. **How to write a new string** — the short protocol every author (human or agent) follows:
   1. Who reads it? Pick the voice; if a restricted audience reads it, no admin words.
   2. The word comes from §1. A concept not there is added first.
   3. A name stays in its base form, with no verb or possessive that must agree with it. The
      sentence must be correct for any name without an edit.
   4. A number beside a word is a plural resource; a date, time, zone or amount is passed in
      already formatted (`%1$s`), never assembled in the string or the screen.
   5. Every locale in the same commit; no symbol glyphs in strings (draw icons).
   6. A setting or status shown on several screens is read through its wording function; a second
      key with the same meaning is a defect.
5. **Enforcement** — which test holds which section, and how exceptions are recorded (`KNOWN_*` map,
   key → reason, exact equality, only shrinks).

## Audiences

Write the audiences down; they decide the forbidden-words rules.

- **Before sign-in** — the reader is unknown: impersonal forms ("Sign-in needed", "Forgot
  password").
- **Admin / owner** — sees settings, modes, assignees, decisions.
- **Dependant or novice** (a child, a guest, a first-week user) — sees facts about *their* items, not
  the machinery behind them: "Checked by AI, then a parent", not "Who checks: AI advises".
- **Shared screen** (a kiosk, a wall display) — read by whoever passes by: no settings words, no
  device words ("kiosk", "tablet"), no role words.

A restricted audience's strings carry a **key prefix** (`kiosk_board_*`, `guest_*`) so a test can
scope a forbidden-words rule to them — with a floor on how many keys the prefix matches, or a rename
of the prefix empties the rule.

## Reserved words

Some words are promises: "AI" written in one script only, a reserved term for the assistant
("Mentor", not "tutor" / "bot"), a word that never appears ("participant", "streak", "penalty" for
a habit). Put them in the table; the test lists them verbatim with the reason in a comment.

## Lifecycle

- The word list is a `stable` doc (→ [`doc-first-agentic-workflow`](../../doc-first-agentic-workflow/SKILL.md)).
  Concrete "now → should be" tables of one pass live in that step's plan, not here; the word list
  only receives their outcome.
- A word chosen by the author when the owner has not decided is marked so ("author's choice — one
  edit of two resource files if the owner picks another"); this keeps the cost of changing it visible.
- English and other locales follow the same meanings; record whether a locale's voice is checked.

*Evidence:* family-planner `docs/40-frontend/ui-words.md` (≈ 80 concept rows, each with "do not
write"), ADR 0058; step-63 review found one status named six ways and two names for the assistant.
