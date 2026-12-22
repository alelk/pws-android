# Voice, names and numbers

Voice rules are about *how* a string speaks, independent of the concept. They are written per
locale, because the defects are grammatical; the method is the same everywhere: **a rule is a regex
over resource values, with a name, a reason, and a ratchet for exceptions.**

## Why a scan and not review

Every string is written by copying the nearest example. If fifty strings use the formal address,
the fifty-first will too, and the reviewer of a twenty-line diff cannot see the other fifty. The
reference project found, after sixty steps of review: fifty strings in the formal register and
twenty-seven formal imperatives, the assistant's acronym in two scripts, fourteen "%1$d tasks"
templates outside plurals ("1 tasks and 32 coins"), names glued to verbs that must agree with the
person's gender, dates as "24.09" next to "24 Sep". None was caught. (Evidence: ADR 0058, step 63.)

## Address form

- **One address form for every signed-in reader**, chosen once. Splitting by role (formal to
  one role, informal to another) doubles every shared screen — errors, threads, notifications — or
  puts a role inside the string; that is exactly how "your answer" in the formal register reached the
  informal-register audience.
- **Before the reader is known — impersonal**: sign-in, sign-up, password reset, verification
  e-mails ("Sign-in needed", "Forgot password", "Account e-mail").
- **No polite filler** ("please") and no formal imperative forms in languages that have them.
- English has no T/V distinction; its voice rules are lighter (no "please", no "Are you sure?" — see
  undo in [`ux-wording-rules.md`](ux-wording-rules.md)). Languages with T/V (ru ты/вы, de du/Sie,
  fr tu/vous, es tú/usted) need the address rule as a regex over pronouns *and* imperative endings.

## Names without agreement

A string with a name placeholder must be correct for every name **without an edit**:

| Like this | Not like this | Why |
|---|---|---|
| "Report · Sam" | "Sam's report" (in an inflected locale: genitive of the name) | the name would need a case form the product does not have |
| "Sam · 'Push-ups' · 2 more" | "Sam submitted 'Push-ups'" (gendered past tense) | the verb agrees with the person's gender in many languages |
| "Sam wants 'Ice cream'" | "Sam asked for 'Ice cream'" (gendered past) | present tense does not agree with gender |
| "Done today" | "What I did today" (gendered past after "I/you") | same, after a pronoun |
| "Reply…" | "Reply to Sam…" (dative of the name) | a case form again |

Rules: the name in its **base form** only; **present tense or verbless** phrases beside it; a
**separator** ("·") instead of a grammatical link. Rich forms ("Sam's profile") wait for a stored
per-person name form (cases, gender) — a later product decision, not a string trick.

Lock (per gendered locale): "past tense after a placeholder" (`%\d\$s\s+<word ending in a past
marker>`) and "past tense after the informal pronoun".

## Numbers

- **Every number beside a word is a plural resource** (`<plurals>`, ICU `{n, plural, …}`,
  `ngettext`). The rule: `%N$d` followed by a word, outside a plural block, is red — except a short
  allowed list of invariant neighbours (units and prepositions: "of", "min", "h", "s", "to").
- **No unlabeled counters** ("8 · 40"). A number on screen says what it counts.
- **Dates and amounts are never digits in a string** ("24.09") — they arrive formatted
  ([`formats.md`](formats.md)).

## Audiences

- **A restricted audience** (dependant, novice, shared screen) has its own forbidden words —
  settings, roles, the machinery ("assignee", "mode", "participant", "attempt", "moderation",
  "transcript", "kiosk"). Scope the rule by key prefix and give the prefix a floor.
- **A fact, not a setting.** Where the admin sees "Who checks: AI advises", the dependant sees
  "Checked by AI, then a person" — and never the title.
- **Banned product words** ("streak", "penalty", "failed" for a habit; "trend", "insight",
  "recommendation" where the product only observes) are a rule of their own, with the step that
  banned them in its name.

## No stubs, state in words

- "Coming soon", "will open later" — not written. A feature that does not exist has no string; the
  space it would take belongs to what exists.
- Status is always in words, never colour alone; colour is redundant emphasis.

## Rule patterns (worked locale: Russian; adapt per language)

The reference project's `values-ru` rules, as a model of what a locale rule set looks like:

| # | Rule | Pattern idea |
|---|---|---|
| 1 | no formal pronouns | whole word `вы|вас|вам|вами|ваш*` (Cyrillic word boundaries, not `\b`) |
| 2 | no formal imperatives | a word ending in `ите|йте|ьте` |
| 3a | the assistant is "AI", not the local acronym | case-sensitive `ИИ` (lower case `ии` is an ordinary ending) |
| 3b | banned words | `тьютор|весов|участник|пожалуйста` |
| 4 | plural | `%N$d` + Cyrillic word outside `<plurals>`, minus invariant neighbours |
| 5 | no digit dates | `\d{1,2}\.\d{2}` |
| 6a/6b | no gendered past after a name / after "ты" | `%N$s` or `Ты` + word ending in `л` |
| 7 | banned habit words | `стрик|штраф|сорвал|провал` |
| 8 | words a pass replaced do not come back | the pass's "do not write" list, anchored where a word is also a legitimate substring (`^Предметы$`) |

Pitfalls the project hit: `\b` does not treat Cyrillic as word characters in every engine — use
explicit lookarounds over the alphabet; an acronym rule must be case-sensitive; a one-word banned
value must be anchored (`^…$`) or it catches legitimate longer strings.

Template: [`../templates/compose/conventions/VoiceRulesTest.kt`](../templates/compose/conventions/VoiceRulesTest.kt).
