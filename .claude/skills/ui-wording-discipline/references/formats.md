# Formats: one formatter per value kind

## Defect

Time assembled by hand in many files: "24.09" next to "24 Sep", "0:12:00" as a status, "0:52 of
0:40", "Europe/Moscow" on screen, "-0" with a hyphen, "score: 80". Each written by someone following
the nearest example; each correct in isolation. *Evidence:* the reference project found it in
twelve files (Evidence: step 63, ADR 0058).

## Rule

Each value kind has **one home**; screens pass the value and receive a string:

| Kind | Like this | Not like this |
|---|---|---|
| day | "today", "tomorrow", "yesterday"; this year "24 Sep"; other year "24 Sep 2025" | 24.09, 24.09.2026 |
| deadline | "by 18:00" (today), "by 25 Sep, 18:00" | "+5 by 24.09.2026, 18:00" |
| date range | one month "21–27 September" (en dash, no spaces); wider "28 September – 4 October" | 21.09–27.09 |
| spent time | "12 min", "1 h 5 min", "52 min of 40" | 0:12:00, 0:52 of 0:40 |
| running timer, audio length | "12:05", "0:24" | — |
| time zone | "Moscow (UTC+3)", "Kolkata (UTC+5:30)"; without an offset — the city | Europe/Moscow |
| signed amount | "+10", "−60" (U+2212 minus), "120"; unit drawn as an icon beside | "-0", "+40 / -0", "points: 80" |
| counters | plurals: "1 task", "5 tasks" | "%1$d tasks", unlabeled "8 · 40" |

## Shape

- **Pure shape functions** choose the form (`dayShape(date, today): DayShape`, `formatDuration(
  minutes)`, `formatSignedPoints(n)`), tested without a UI runtime for every boundary (midnight,
  year change, zero, negative, 59/60 minutes).
- **Thin locale-aware wrappers** resolve month names and units from resources for the current
  locale.
- The resource string takes an **already formatted** `%1$s`; it never contains digits or a sign.
- The zone's offset comes from the platform (browser `Intl` `longOffset`, a date-time library
  elsewhere) and may be unknown (`null`) — then the city alone. The city is a resource table for the
  zones your users live in; otherwise the last segment of the IANA id with `_` → space.

## Lock (`FormattingRulesTest`)

Scan UI sources for hand assembly outside the allowed files:

| Rule id | Pattern (Kotlin example) | Allowed files |
|---|---|---|
| `pad` | `padStart(2, '0')` | the date formatter; a time *input* field (typing needs two fixed digits); anything not time at all (hex colours), each with its reason |
| `digits` | `.dayOfMonth}.` / `monthNumber.toString()` | the date formatter |
| `sign` | a string literal starting with `+$`, `-$`, `−$` | the amount formatter; the zone formatter (UTC sign) |

Allowed files are a `Map<file, reason>`; violations not yet moved are `KNOWN_VIOLATIONS:
Set<file to ruleId>` compared by exact equality. Guard: sources ≥ N files and the formatter file
exists (a moved folder would empty the scan). For other stacks the patterns change (`padStart` in
TS, `String(format: "%02d")` in Swift, `toLocaleDateString` called outside the formatter), the
method does not.

Template: [`../templates/compose/conventions/FormattingRulesTest.kt`](../templates/compose/conventions/FormattingRulesTest.kt).
