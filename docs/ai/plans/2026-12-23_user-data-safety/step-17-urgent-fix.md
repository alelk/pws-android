---
status: todo
owner: Alex
updated: 2026-12-23
related: [ README.md, findings.md, ../../../testing-backup-real-device.md ]
---

# Шаг 17. Срочное исправление

**Цель.** Копия со старого телефона применяется один раз и не откатывает новое. Файл с данными не удаляется при ошибке.
Тексты песен не уходят в телеметрию. Повреждённый файл не ломает запуск.

**Закрывает:** P1, P2, P3, P5, P6, P9, T1, T2, S1, M8.

**Мина шага.** *P2 исправлен, но при обновлении с 3.8.1 старый файл либо применяется ещё раз и откатывает правки, либо
выбрасывается неприменённым.*

**Вне объёма:** терпимое чтение, полный бэкап, `KeepExisting` (шаг 19); остаток в облачной копии и при ручном импорте (19.5).

**Что останется до 19.3** (записать в заметки к выпуску не нужно, исполнителю — знать): при установке *следующего* сборника
копия ещё может один раз вернуть старый текст песни, которая есть в обоих сборниках, и старый цвет своего тега.

---

## Ветка и сборка

**`fix/pending-restore` от `next`.** Там 3.8.2-rc.1 на ядре 4.0.0-rc.1; новое ядро шагу не нужно.

- PR в `next` → Robolectric-тесты прогоняет CI.
- Ошибки ловить через `catchingFailure` (`CatchingFailure.kt`): тогда новых записей в `KNOWN_ANDROID_CATCHING`
  (`AdapterCatchingRatchetTest.kt`) не нужно, а запись `PwsBackupAgent.kt` уходит (правка оркестратора).
- Перед отправкой в магазины поднять `versionCode` (`build.gradle.kts:6`, сейчас 50 — такой же в выпущенной 3.8.1). `app.version` и
  `CHANGELOG.md` меняет semantic-release.

**Запасной путь — из `master`**, если 3.8.2 задерживается, а исправление нужно раньше. `master` рассчитан на ядро 3.4.0, а
`settings.gradle.kts` сам подключает соседнюю папку `../pws-core`, поэтому нужны две рабочие копии рядом:

```bash
# из корня pws-android
git worktree add ../pws-hotfix/pws-android -b fix/pending-restore-hotfix master
git -C ../pws-core worktree add ../pws-hotfix/pws-core v3.4.0
```

- В песочнице сборки всех проектов пишут в одну папку. Перед сборкой задать отдельную: `export SBX_BUILD_ROOT=<папка>`,
  иначе классы двух веток перемешаются.
- `local.properties` скопировать руками, не коммитить.
- `catchingFailure` и её тестов на `master` нет: написать `try`/`catch`, отмену пробросить первой.
- После выпуска влить `master` в `next`; при конфликтах побеждает версия шага 17 из `next`.

---

## Файлы на диске (`filesDir`)

| Файл | Что значит |
|------|------------|
| `pending_user_restore.yaml` | то, что ещё **не применено** (имя прежнее) |
| `pending_user_restore.original.yaml` | копия целиком, какой пришла. Есть рядом → файл уже принят новой версией |
| `pending_user_restore.unreadable-<N>.yaml` | не разобрался версией с `versionCode` = N |

Запись любого из них: временный файл в той же папке → `fd.sync()` → `renameTo`. `renameTo` вернул `false` → исключение.

**Деление копии по установленным сборникам**

| Вид записи | Применить сейчас | Остаток |
|------------|------------------|---------|
| песни, избранное, история, настройки сборников | сборник установлен | сборника нет |
| тег | номера песен из установленных сборников; тег совсем без номеров | номера из остальных; номеров нет → тега в остатке нет |
| тема | да | — |
| `metadata` | копируется | копируется |

Сборник песни — это `song.number.bookId` (по нему же ищет восстановление). Остаток без записей = `null`.

---

## Этап 17.1 — Замки и перенос логики без изменения поведения · модель: opus

**Прочитать:** findings §2.1, §2.3; `PwsBackupAgent.kt`, `AndroidAppStartupTasks.kt`, `di/StartupModule.kt`,
`PwsComposeApplication.kt`, `BackupManager.kt`, `telemetry/AppMetricaTelemetry.kt`; тесты `PendingRestoreAfterInstallTest`,
`AndroidAppStartupTasksTest`; в ядре — `AppStartupModel.kt:56–69`; скилл `the-mine-and-locks`.

**Решения этапа**

- Сегодняшний код нельзя проверить на JVM: он принимает `Context`. Поэтому сначала перенос «как есть», отдельным коммитом
  (отступление от правила «в x.1 только тесты»: без шва замки некуда поставить).
- Класс `PendingRestore` (`:app-compose`, без Android):

```kotlin
/** Данные со старого телефона, которые ещё не применены. Только папка и лямбды — проверяется на JVM. */
internal class PendingRestore(
  private val dir: File,
  private val versionCode: Int,
  private val installedBooks: suspend () -> Set<BookId>,
  private val exportOwn: suspend () -> Backup,
  private val restore: suspend (Backup) -> Unit,        // бросает, если восстановление отклонено
  private val telemetry: Telemetry,
  private val read: (String) -> Backup = BackupService()::readFromString,
  private val write: (File, ByteArray) -> Unit = ::writeDurably,
) {
  fun accept(bytes: ByteArray)   // копия пришла (onRestore)
  suspend fun prepare()          // при запуске, до ворот
  suspend fun apply()            // при запуске и после установки сборника
}
```

  В 17.1 `accept` и `apply` делают то же, что код сегодня, `prepare` пуст.
- `AppMetricaTelemetry` получает внутренний параметр — куда отдавать ошибку (`sendError: (String, String?, Throwable) -> Unit`,
  по умолчанию `AppMetrica::reportError`). Поведение то же.

**Работа**

1. Перенести код; `PwsBackupAgent.applyPendingRestoreIfNeeded` и `pendingRestoreFile` остаются тонкой обёрткой.
2. **L1 `PendingRestoreTest`** — временная папка, поддельные `restore` (записывает, что ему дали) и `installedBooks`:

| Тест | Вид |
|------|-----|
| стоит один сборник из двух: первый проход применил его часть, второй проход **не вызвал** восстановление | `PENDING(17.2)` |
| *пара:* поставлен второй сборник → пришла его часть, файла больше нет, `original` побайтно прежний | `PENDING(17.2)` |
| сборник появился **во время** восстановления → его записи остались в файле | `PENDING(17.2)` |
| недостающий сборник назван только в теге или только в настройках → файл остаётся | `PENDING(17.2)` |
| отказ восстановления → файл побайтно прежний и записана ошибка | `PENDING(17.2)` |
| запись остатка упала → файл прежний, следующий проход повторился | `PENDING(17.2)` |
| файл не разобрался → переименован, записана ошибка; та же версия его не трогает; следующая версия вернула и применила — **даже когда сборники уже стоят** | `PENDING(17.2)` |
| файл от 3.8.1, его записи уже есть в базе → стал остатком, восстановление не вызвано | `PENDING(17.2)` |
| файл от 3.8.1, ни одной его записи в базе нет → применился | `PENDING(17.2)` |
| `installedBooks` бросил, диск не читается → проход **не бросает**, ошибка записана | `PENDING(17.2)` |
| отмена проброшена; файл либо прежний, либо уже остаток | `PENDING(17.2)` |
| сборников нет → ничего не тронуто | сторож |

3. **L5 `TelemetryCarriesNoMessageTest`**: слово-маяк в сообщении, в причине, в `suppressed` и в настоящей ошибке
   `BackupService().readFromString` на испорченном бэкапе (`lyric: "маяк…`) → в том, что ушло в `sendError`, маяка нет —
   `PENDING(17.3)`. *Пол:* класс исключения и непустой стек на месте. Скан `:app-compose` и `:data:*`: второй аргумент
   `recordError` — строковый литерал; найдено ≥ 15 мест.
4. Каждый `PENDING` доказать красным по смыслу: снять пометку, прогнать, записать строку отказа в заметки.

**Владеет (пишет):** `PendingRestore.kt`, `PwsBackupAgent.kt`, `AppMetricaTelemetry.kt` (только шов), два новых теста.
**Проверки:** `:app-compose:testRuDebugUnitTest --tests '*PendingRestoreTest' --tests '*TelemetryCarriesNoMessageTest'`; gate.
**Готово, когда:** перенос не изменил поведение (`PendingRestoreAfterInstallTest` зелёный в CI без правки ожиданий); у каждого
замка есть строка красного доказательства.
**Заметки исполнителя:** —

---

## Этап 17.2 — Один раз на сборник, ничего не удаляется, ошибки видны · модель: opus

**Прочитать:** заметки 17.1; README DS3–DS7; таблицы выше.

**`apply()`** — весь проход под `Mutex` и `NonCancellable`: `AppStartupModel` отменяет прошлый вызов, когда меняется число
сборников, а проход не должен оборваться между базой и файлом.

1. Прочитать установленные сборники. Пусто → выйти.
2. Файла нет → выйти. Не читается с диска → `pending_restore_failed`, выйти.
3. Не разобрался → переименовать в `unreadable-<versionCode>`, `pending_restore_unreadable`, выйти.
4. Разделить по списку из п. 1. Применять нечего → выйти, файл не переписывать.
5. Восстановить часть. Отказ → `pending_restore_refused`, выйти, файл прежний.
6. Записать остаток; остатка нет → удалить файл (`original` лежит рядом).

**`prepare()`** — первым делом в фоновой задаче `PwsComposeApplication`, до миграции старой базы и до ворот:

1. Файла нет, есть `unreadable-<N>` и N ≠ текущей версии → сначала записать `original` (если его нет), потом вернуть прежнее
   имя. `original` здесь обязателен: без него п. 3 примет файл за уже применённый.
2. Есть `original` → выйти.
3. `original` нет → файл от 3.4.0–3.8.1:
   - не разобрался → как в `apply()`, п. 3;
   - сборники стоят, и хотя бы одна запись части (избранное, просмотр, правка, имя тега) есть в `exportOwn()` → файл :=
     остаток;
   - иначе файл не трогать;
   - в обоих случаях последним записать `original` — прежний файл целиком.

**`accept(bytes)`** — записать файл, затем `original`. Нужна только папка: в `onRestore` Koin может отсутствовать.

Общее для трёх: наружу не выходит ничего, кроме отмены; остальное → `pending_restore_failed`.

**Работа**

1. Логика выше + `BackupSplit.kt` (`Backup.split(installed): BackupSplit(part, rest)`) в `:app-compose`; в 19.3 переедет в ядро.
2. `onRestore`: читать, пока не получено `dataSize` байт (P5).
3. `BackupManager.restoreBackup` бросает `BackupRestoreRefused(section, …) : IllegalStateException`; в телеметрию —
   `TelemetryAttr.STAGE = section`. Новых имён событий нет: словарь закрыт в ядре, событие появится в 19.5.
4. `StartupModule`: `single { PendingRestore(…) }`, `applyPendingRestore = { get<PendingRestore>().apply() }`.
5. Снять `PENDING(17.2)`, ожидания не менять.
6. `PendingRestoreAfterInstallTest`: можно менять только вызовы, снимок `PENDING_RESTORE_GOLDEN` остаётся прежним.
7. `docs/testing-backup-real-device.md`: «применяет и удаляет файл» → как теперь.

**Владеет:** `PendingRestore.kt`, `BackupSplit.kt`, `PwsBackupAgent.kt`, `BackupManager.kt`, `PwsComposeApplication.kt`; `di/` — через
оркестратора.
**Готово, когда:** `grep -rn "PENDING(17.2)"` пуст; в `PwsBackupAgent.kt` нет `delete()` и `runCatching`; gate зелёный; CI зелёный.
**Заметки исполнителя:** —

---

## Этап 17.3 — Телеметрия без сообщений исключений · модель: sonnet

**Прочитать:** findings §2.3; `AppMetricaTelemetry.kt`; `docs/privacy-policy.md` §1–2; `docs/monitoring.md` §2;
`proguard-rules.pro:1–20`.

**Решения этапа**

- `Throwable.withoutMessages()`: новое исключение, где вместо сообщения — имя класса; стек скопирован; причины — так же,
  не глубже 8; `suppressed` отбрасывается. Из сообщения SQLite сохраняется только код (`code 787 SQLITE_CONSTRAINT_FOREIGNKEY`):
  по нему видна причина.
- Применяется в одном месте для пойманных ошибок (`recordError`) и в одном для падений (`withCrashTransformer`).
- Имена классов в release обфусцированы (T2) → `-keepnames class * extends java.lang.Throwable` в `proguard-rules.pro` с
  комментарием «почему». Это не запрещённый `-keep …** { *; }`: неиспользуемые классы по-прежнему удаляются.

**Ловушка.** Описания `withCrashTransformer` в документации AppMetrica не нашёл, есть только метод в jar 8.5.1. Проверить на
debug-сборке: SDK там пишет отправку в logcat (`withLogs()`). Не работает → `withCrashReporting(false)` и свой
`Thread.UncaughtExceptionHandler`: `AppMetrica.reportUnhandledException(e.withoutMessages())`, затем прежний обработчик.

**Работа:** функция и тест на неё; подключение; снять `PENDING(17.3)`; `docs/monitoring.md` — абзац «сообщения исключений не
отправляются».
**Готово, когда:** L5 зелёный; на debug-сборке в logcat нет маяка ни при импорте испорченного файла, ни при падении (не
проверено → в «not run» с этой инструкцией).
**Заметки исполнителя:** —

---

## Этап 17.4 — Повреждённые файлы · модель: haiku

**Прочитать:** `ThemePreferences.kt`, `openReadOnlyDatabase.kt`, `StorageNamesPinnedTest.kt`, README DS18.

1. `ThemePreferences.kt:16`: `preferencesDataStore(name = "app-settings", corruptionHandler = ReplaceFileCorruptionHandler { … })`
   → пустые настройки. В обработчике — `GlobalContext.getOrNull()?.getOrNull<Telemetry>()?.recordError(it, "app_settings_corrupted")`.
2. `openReadOnlyDatabase.kt:28`: открыть с обработчиком, который только пишет в лог. Комментарий: стандартный обработчик Android
   удаляет файл повреждённой базы.
3. Тесты:
   - скан на JVM: у `app-settings` обработчик есть, у `pws-app-preferences` — нет, у `AndroidSQLiteDatabase.openDatabase(` — есть;
   - Robolectric (CI): мусор в файле `app-settings` → читается как пустой, запись работает;
   - Robolectric (CI), рядом с `MigrateLegacyDatabaseFileTest`: в старой базе испорчена страница таблицы → чтение падает,
     **файл на месте**. Красным доказывается без п. 2.

**Не делать:** ничего с `pws-app-preferences`, даже «для единообразия».
**К сведению:** в rustore после сброса настроек импорт настроек старого приложения выполнится ещё раз (его отметка лежит там
же). Это только вид экрана.
**Готово, когда:** скан зелёный, CI зелёный.
**Заметки исполнителя:** —

---

## Приёмка шага

| Что | Ожидается |
|-----|-----------|
| `grep -rn "PENDING(17" app-compose/src` | пусто |
| `grep -n "delete()\|runCatching" …/PwsBackupAgent.kt` | пусто |
| тестов в `PendingRestoreTest` | ≥ 12, пара к каждому запрету |
| ручная проверка мины (README §5) | пройдена владельцем |
| обновление 3.8.1 → новая сборка на телефоне, где стоит **часть** сборников старой копии | правки, сделанные в 3.8.1 после последнего запуска, на месте; после установки недостающего сборника его избранное появилось |
