---
status: stable
owner: Alex
updated: 2026-12-23
related: [ README.md, findings.md ]
---

# Шаг 18. Чистки

**Цель.** Меньше кода, baseline 948 → ≈ 40 записей, документы совпадают с кодом. Поведение приложения не меняется.

**Закрывает:** C1–C5. **Ответы владельца:** В6 (18.1), В7 (18.1).

**Мина шага.** *В огромном диффе автоформата проехала правка, которая меняет поведение, — и её никто не увидел.* Замок —
проверка токенов в 18.2: она называет каждое отличие, кроме пробелов.

**Когда начинать.** Шаг 17 слит в `next`, и открытых веток с правками Kotlin нет: автоформат меняет 57 файлов из 211 и
конфликтует с любой такой веткой.

**Вне объёма:** автоформат pws-core (там предел строки уже 160), переименование файлов ради `standard:filename`, упрощение длинных
методов.

---

## Этап 18.1 — Мёртвый код (★ В6) и остатки (★ В7) · модель: haiku

**Прочитать:** findings §2.8, C1 и C5.

**Мёртвый код** (В6 = «да»; «нет» → пропустить этот список, остальное сделать)

1. Удалить в `data/db-android/src/`: `main/…/provider/PwsDataProvider.kt`, `main/…/provider/SongTextSuggestions.kt`,
   `test/…/provider/SongTextSuggestionsTest.kt`.
2. `SearchSchemaAndroidTest.kt`: убрать блок `suggestionsByText(…)` (`:129–133`) и ставшие лишними import. Проверки
   `findBySongText` рядом остаются.
3. `pwsDbForTest.kt:10` — комментарий без упоминания провайдера.
4. `DB_AUTHORITY` / `db_authority` — удалить все строки: `data/db-android/build.gradle.kts:42,43,63,64,68,69,73,74`;
   `app-compose/build.gradle.kts:127,143,149,155,244–246`; в `convention-plugins` — `RustoreInvariants.DB_AUTHORITY`,
   `dbAuthority` и его проверка в `VerifyRustoreInvariantsTask`, фраза про content provider в KDoc.
5. `docs/release-workflow.md:171` — убрать `db_authority` из списка неизменяемого. Это безопасно: система сверяет authority
   только у провайдера из манифеста, а его там нет. `applicationId`, `versionCode`, `minSdk` **остаются под проверкой**.
6. `helper/unzip.kt` перенести из `src/main` в `src/test`.
7. pws-core, отдельный коммит: удалить `getSuggestionsBySongLyric`, `getSuggestionsBySongNumber`, `getSuggestionsBySongName` из
   `data/db-room/src/androidMain/…/song/SongDao.kt` (сам `actual interface` остаётся) и шесть отладочных `println` (findings C5).
   Выпуск ядра для этого не нужен.

**Остатки**

8. Удалить `kotlin-js-store/`; строки `CLAUDE.md:85`, `AGENTS.md:336`.
9. В7 = «да»: удалить `build-compose.sh`; `AGENTS.md:30` и `docs/MODULES.md:119` → команда gate из `AGENTS.md`. «Нет» → приписать
   в обоих местах «только для локальной проверки: подпись и размер DEX проверяет CI».
10. Baseline'ы двух задетых модулей перезаписать: `./gradlew :<модуль>:ktlintGenerateBaseline :<модуль>:detektBaseline`.
    В диффе — **только удалённые строки**.

**Готово, когда:** `grep -rniE "db_?authority|PwsDataProvider|SongTextSuggestions|getSuggestionsBy" --include=*.kt --include=*.kts` пуст в
обоих репозиториях; `./gradlew :app-compose:verifyRustoreReleaseInvariants` зелёная; gate зелёный.
**Заметки исполнителя:** сделано 2026-12-23 (В6, В7 = «да»).

- Пункты 1–9 выполнены. Пользователей у удалённого не нашлось (манифесты, ProGuard, скрипты, CI, pws-core).
- **Не тронут `CLAUDE.md:85`** (`kotlin-js-store/`): правку CLAUDE.md исполнитель по заданию агента не делает — убрать при
  коммите или в 18.3.
- Сверх списка: удалены строки `PwsDataProvider.kt` в `AGENTS.md` и `docs/MODULES.md`; `resValues = true` в `db-android`
  (без `resValue` не нужен).
- `unzip.kt` переехал в `src/test` как `Unzip.kt`, тело цикла вынесено в `extract` — чтобы baseline только уменьшился.
- Baseline: удалены только строки (73). pws-core: ветка `feature/user-data-safety` от `next`.
- Проверки: grep пуст; `verifyRustoreReleaseInvariants` зелёная; gate `exit=1` только на Robolectric-классах из
  `.gate/env-failures.txt` (`SongTextSuggestionsTest` из списка убран); в pws-core зелёные `compileAndroidMain`, `jvmTest`
  (`features`, `repo-room`, `domain`, `db-room`), detekt и ktlint.
- **Здесь не запускалось:** Robolectric-тесты `:data:db-android` (в том числе на перенесённом `unzip` и `SearchSchemaAndroidTest`) — их
  прогонит CI.

---

## Этап 18.2 — Предел строки и автоформат · модель: haiku

**Прочитать:** findings §2.8, «Опыт C4»; `AGENTS.md:258–267`.

**Работа** — пять коммитов, строго по порядку:

| Коммит | Что |
|--------|-----|
| 1 | `detekt.yml`, раздел `style`: `MaxLineLength: { maxLineLength: 160 }` с комментарием, как в `pws-core/detekt.yml:25`. Перезаписать `detekt-baseline.xml` трёх модулей |
| 2 | `:data:content-delivery` |
| 3 | `:data:db-android` |
| 4 | `:app-compose` |
| 5 | `.git-blame-ignore-revs` с SHA коммитов 2–4 (GitHub учитывает его сам; PR здесь сливаются merge-коммитом, SHA не меняются) |

Коммиты 2–4 одинаковы: `./gradlew :<модуль>:ktlintFormat` → перезаписать оба baseline → проверка токенов → gate. **Руками в
этих коммитах ничего не править.**

**Проверка токенов.** Сравнить каждый файл до и после, не учитывая пробелы, запятую перед закрывающей скобкой и порядок import.
На 2026-12-23 отличия ровно такие:

| Модуль | Отличия |
|--------|---------|
| content-delivery | 6 пар `{ }` в `if/else` (два теста); import `bodyAsBytes` |
| db-android | 6 пар `{ }` (`fetchData`, `PwsDb2xDataProvider`, `unzip`); 7 `;`; 1 import в тесте; отступы в 9 многострочных строках, две из них — SQL чтения старых баз |
| app-compose | одна `;` в `PwsBackupAgent` (после шага 17 её может не быть) |

Любое другое отличие → остановиться и записать. Для многострочных строк сравнить значение **после** `trimMargin()` /
`trimIndent()`: оно не должно измениться.

**Ожидаемый baseline:** ktlint 20 (имена файлов — 11, `@Composable` с большой буквы — 6, имена свойств — 3); detekt ≈ 20, длинных
строк 0.

**Готово, когда:** числа близки к ожидаемым; ни один baseline не вырос; `MigrateDataFromPrevDatabaseTest` зелёный в CI (он читает
старые базы тем самым SQL).
**Заметки исполнителя:** сделано 2026-12-23, пять коммитов по порядку.

| Модуль | ktlint: было → стало | detekt: было → после предела 160 → стало |
|--------|----------------------|------------------------------------------|
| content-delivery | 397 → 2 | 17 → 2 → 0 |
| db-android | 323 → 11 | 63 → 23 → 12 |
| app-compose | 64 → 6 | 25 → 3 → 3 |
| **всего** | **784 → 19** | **105 → 28 → 15** (длинных строк 0) |

- **Отличия кроме пробелов, запятых и порядка import** (все из таблицы выше, новых нет):
  content-delivery — 6 пар `{ }`, import `bodyAsBytes`; db-android — 4 пары `{ }` (`fetchData`, `PwsDb2xDataProvider`; в
  `Unzip.kt` править было нечего после 18.1), 7 `;`, 1 import в тесте, отступы 9 многострочных строк (значение после
  `trimIndent()` то же, подстановок в них нет); app-compose — ни одного (`;` в `PwsBackupAgent` ушла с шагом 17).
- Новые строки в диффах baseline — прежние записи со сдвинутым номером строки или переформатированным текстом; ни один не вырос.
- ktlint 19 вместо 20: `unzip.kt` переименован в 18.1.
- Gate после каждого модуля: `exit=1` только на классах из `.gate/env-failures.txt`; компиляция, ktlint и detekt зелёные.
  Запускать с `LANG=C.UTF-8`: без него Gradle не пишет отчёты тестов с не-ASCII именами, и XML модулей `:data:*` пропадает.
- **Здесь не запускалось:** Robolectric-тесты, в том числе `MigrateDataFromPrevDatabaseTest` (старые базы тем самым SQL), —
  ждут CI.

---

## Этап 18.3 — Документы по факту и тест на `AGENTS.md` · модель: sonnet

**Прочитать:** findings C2, C3; `AGENTS.md`, `CLAUDE.md`, `docs/{ARCHITECTURE,MODULES,data-security,release-workflow}.md`; код, который
они описывают.

**Решения этапа**

- Версии из `AGENTS.md` **убрать**: «JDK 21; версии — в `gradle/libs.versions.toml`». Нет копии — нечему устаревать.
- `docs/data-security.md` переписать коротко. Сегодня: файлы сборников зашифрованы (`BundleCrypto`),
  `pws.db` — SQLCipher, её пароль зашифрован AES-GCM ключом из Keystore. Раздел о ключе подправит ещё 20.2: здесь — как есть сейчас.

**Работа**

1. `AGENTS.md`: строка 18; пакеты в строках 44–46 (`com.alelk.pws.pwapp`, `.uk`, `.full`); §6 — `initDatabase.kt` (создаёт папку базы),
   `KeyManager.kt`, убрать несуществующие `markBuiltInBooks.kt` и `databaseCallbacks.kt`, добавить
   `SelfHealingOpenHelperFactory.kt` и `discardHalfCreatedDatabase.kt`.
2. `docs/MODULES.md:34,70,74–76`, `docs/ARCHITECTURE.md:22,45–60`, `docs/release-workflow.md:59` (`fetch-db.sh`).
3. `CLAUDE.md:72–76`: три плана, которых нет в `docs/ai/plans/`, — убрать; что из них осталось недоделанным (T-001/T-002, T-019/T-021),
   оставить одной строкой.
4. **`AgentsFactsTest`** (`:app-compose`, `architecture/`), JVM:
   - таблица вариантов в `AGENTS.md` == `applicationId` и `applicationIdSuffix` из `app-compose/build.gradle.kts`;
   - каждый упомянутый в `AGENTS.md`, `CLAUDE.md`, `docs/MODULES.md` файл `.kt` / `.sh` / `.md` этого репозитория существует. Пол: найдено
     не меньше 60 упоминаний (сейчас 82). Исключения — картой с причиной.
   Доказать красным: вернуть старый пакет `ru`; вписать `markBuiltInBooks.kt`.

**Готово, когда:** тест зелёный и дважды доказан красным; `grep -rn "sqlcipher_export\|dbz.enc\|fetch-db\|initDatabase()" docs/*.md AGENTS.md`
не находит описаний старого устройства.
**Заметки исполнителя:** сделано 2026-12-23.

- Пункты 1–4 выполнены; `docs/data-security.md` переписан заново. `docs/testing-backup-real-device.md` про «удаляет файл» уже был
  поправлен на шаге 17.
- `AgentsFactsTest`: 105 упоминаний (пол 60); исключения — `PwsSchema.kt`, `DbTypeConverters.kt` (pws-core), `SKILL.md`; `.claude/`,
  `.junie/` не индексируются. Карта сверяется точным равенством.
- Красным доказан: старый пакет `ru` → «Values differed at keys ru»; `markBuiltInBooks.kt` → «Not found: (AGENTS.md,
  markBuiltInBooks.kt)». На документах до правки были красными оба теста.
- Сверх плана: в `app-compose/build.gradle.kts` читаемые тестом документы объявлены входами unit-тестов (иначе правка одного
  документа оставляет тест UP-TO-DATE). Исправлены и другие неверные факты в тех же документах (E2E, `*ExternalActions`, секреты и
  seed-books в `release-workflow.md`, граф модулей).
- Gate: `exit=1` только на классах из `.gate/env-failures.txt`. Robolectric-тесты здесь не запускались.

---

## Приёмка шага

| Что | Было | Ожидается |
|-----|------|-----------|
| записей ktlint | 826 | 20 |
| записей detekt | 122 | ≈ 20 |
| строк мёртвого кода и его тестов | есть | 0 |
| изменений в APK, кроме удалённого провайдера | — | нет: тесты зелёные без правки ожиданий |
