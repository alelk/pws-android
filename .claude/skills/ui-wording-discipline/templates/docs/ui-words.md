---
status: draft
owner: <owner>
updated: <date>
related: [ ../60-decisions/NNNN-interface-words.md, ../20-domain/glossary.md, design-system.md ]
---

# Interface words

> The working vocabulary of **what is written on the screen**: concepts, voice, formats and how to
> write a new string. The decision and its reasons — the decision record; names in code — the domain glossary
> (there `Submission`, here "report"). One pass's "now → should be" tables live in that step's plan;
> this file receives only their outcome.

**Enforced by the build:** `VoiceRulesTest` (voice, banned words — locales: <list>),
`FormattingRulesTest` (formats), `OneWordPerConceptTest` (shared concepts), `ResourceKeysTest`
(locale parity). Unchecked: <locales without voice rules>.

## 1. Concepts

| Concept | On screen | Do not write | Audience |
|---|---|---|---|
| An item waits for a person's decision | status **"In review"**, action **"Decide"**; to the submitter **"Waiting for a person"** | Waiting for review, Pending decision, Awaiting you | all |
| The machine | **AI** (Latin script); its review — "AI review"; the assistant — **"<name>"** | <local acronym>, bot, model, tutor | all |
| Who approves submissions | title everywhere **"Who approves"**; values **"No check"**, **"A person"**, **"AI advises, a person decides"** (short **"AI advises"**), **"AI decides on its own"** (short **"AI decides"**), one hint line each; inherited: **"Same as workspace · AI advises"**. Words from `ApprovalModeWording` only | Approval mode, Trust level, Who accepts, How work is accepted | admins; members see a fact: "Checked by AI, then a person" |
| A member | by name or role; counters through plurals | participant, user (on screen) | all |
| A feature that does not exist yet | — no string — | coming soon, will open later | all |

## 2. Voice

- **Address:** <informal | formal | impersonal> to every signed-in reader; **impersonal before
  sign-in** (sign-in, sign-up, password, e-mails). No "please".
- **Names:** base form only, no verb or possessive that must agree with the person; present tense or
  verbless; separator **"·"**. A sentence is correct for every name without an edit.

  | Like this | Not like this |
  |---|---|
  | Report · Sam | Sam's report |
  | Sam · "Push-ups" · 2 more | Sam submitted "Push-ups" · 2 more |
  | Sam wants "Ice cream" | Sam asked for "Ice cream" |

- **Restricted audiences** (<dependant / guest / shared screen>): no admin words — assignee, mode,
  decision, policy, participant. Their keys carry the prefix `<prefix>_`.
- **State in words**, not only colour: "In review", "running 12 min", "Approved · 11:05".

## 3. Formats

Only through `<DateFormat file>` and `<AmountWording file>`; hand assembly fails `FormattingRulesTest`.

| What | Like this | Not like this |
|---|---|---|
| Day | today, tomorrow, yesterday; this year "24 Sep"; other "24 Sep 2025" | 24.09, 24.09.2026 |
| Deadline | "by 18:00", "by 25 Sep, 18:00" | by 24.09.2026, 18:00 |
| Range | "21–27 September"; "28 September – 4 October" | 21.09–27.09 |
| Spent time | "12 min", "1 h 5 min", "52 min of 40" | 0:12:00 |
| Time zone | "Moscow (UTC+3)" | Europe/Moscow |
| Signed amount | "+10", "−60" (U+2212) | -0, +40 / -0 |
| Counters | plurals: "1 item", "5 items" | "%1$d items", "8 · 40" |

## 4. How to write a new string

1. **Who reads it?** Pick the voice; a restricted audience gets no admin words.
2. **The word comes from §1.** A concept not there is added to §1 first.
3. **A name stays in its base form**, with nothing that must agree with it.
4. **A number beside a word is a plural; a date, time, zone or amount is passed in formatted**
   (`%1$s`), never built in the string.
5. **Every locale in the same commit**; no symbol glyphs (★ ✓ ⌘) — a drawn icon beside the text.
6. **A concept shown on several screens is read through its wording function**; a second key with the
   same meaning is a defect (`OneWordPerConceptTest`).

Exceptions to a rule are a line in the test's `KNOWN_*` map, "key → reason"; the map is compared by
exact equality and only shrinks.
