# The same checks on other stacks

The templates scan Compose Multiplatform resources (`composeResources/values*/strings.xml`) from a
JVM test. Every check is "read all values of a locale" plus "grep the sources for a key pattern";
only the reader changes.

| Stack | Values of a locale | Plural block | A key read in source |
|---|---|---|---|
| Compose Multiplatform / Android | `values[-xx]/strings.xml`: `<string name>`, `<plurals name><item quantity>` | `<plurals>` | `Res.string.key`, `R.string.key`, import of `…generated.resources.key` |
| i18next / FormatJS (JSON) | `locales/xx/*.json`, nested keys flattened with `.` | ICU `{count, plural, one {…} other {…}}` or i18next `key_one` / `key_other` | `t('family.key')`, `<Trans i18nKey=…>`, `defineMessages({ id: … })` |
| Apple String Catalog | `Localizable.xcstrings` (JSON: `strings.<key>.localizations.<xx>.stringUnit.value`) | `variations.plural` | `String(localized: "key")`, `Text("key")` |
| gettext | `xx.po`: `msgid` / `msgstr`, `msgid_plural` / `msgstr[n]` | `msgid_plural` | `_("…")`, `ngettext(…)` |

Notes per check:

- **Plural rule.** In ICU/i18next a number outside a plural block looks like `{count}` or
  `{{count}}` followed by a word, not `%1$d`; with gettext the key *is* the English text, so the
  synonym list also applies to `msgid`.
- **Owner-only readers.** In TS the reader pattern is the key prefix inside `t('…')`; with key-as-text
  systems (gettext, `Text("…")` in SwiftUI) give shared concepts explicit keys so a reader can be
  found at all.
- **Removed keys.** JSON and catalogs keep stale keys silently (extractors do not always prune);
  the removed-keys check is as necessary as on Android.
- **Where to run.** Any test runner of the project (Kotest, Jest/Vitest, XCTest, pytest) or a CI
  script; it must run inside the one mandatory build gate, not as an optional lint.
- **Floors.** Count values and source files first, in every stack — the vacuous green is the same.

The rules (word list, one voice per locale, names without agreement, plurals, one formatter per
kind, one wording function per shared concept) do not depend on the stack.
