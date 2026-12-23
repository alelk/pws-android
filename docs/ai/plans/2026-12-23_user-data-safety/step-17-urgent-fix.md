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

**Заметки исполнителя**

**Статус: done (2026-12-23)**, opus. Не коммичено. Логи: `.gate/android-17.1*.log`. Robolectric (`PendingRestoreAfterInstallTest`) — «not run», ждёт CI.

*Коммит 1 — перенос:* `PendingRestore.kt` (новый), `PwsBackupAgent.kt`, `AppMetricaTelemetry.kt`, `AdapterCatchingRatchetTest.kt` (только минус).
*Коммит 2 — замки:* `PendingRestoreTest.kt` (20 тестов: 4 сторожа, 16 `PENDING(17.2)`), `telemetry/TelemetryCarriesNoMessageTest.kt` (8: 4 зелёных,
4 `PENDING(17.3)`).

**Решения**

- **O-17.1-1.** `runCatching` → `catchingFailure`, как велит план. Единственное отличие от прежнего кода: `Error` (например, `OutOfMemoryError`)
  теперь не глотается. Раньше при разборе он удалял файл.
- **O-17.1-2.** «Сборников нет» по-прежнему спрашивает `books.count()` — внутри лямбды `installedBooks` в обёртке. Отличие видно только при
  «`books` не пуста, `installed_books` пуста», а сюда приложение приходит лишь при `installed_books > 0` (`onBooksInstalled`).
- **O-17.1-3.** `accept` пишет `File::writeBytes`, как раньше; `writeDurably` — это уже 17.2. Телеметрия в обёртке и в `onRestore` — `NoOpTelemetry`
  (сегодня восстановление молчит): **17.2 обязан подключить настоящую**.
- **O-17.1-4.** Любое исключение `restore`, кроме отмены, — это отказ → `pending_restore_refused`. Замок ждёт именно эту метку.
- **O-17.1-5.** В `AppMetricaTelemetry` второй шов, `putErrorEnvironment`: без него `recordError` на JVM падает (`HandlerThread not mocked`).
- **O-17.1-6.** `KNOWN_ANDROID_CATCHING`: запись `PwsBackupAgent.kt` убрана, пол 21 → 19 — иначе gate красный.
- Сверх таблицы L1: сторожа «все сборники стоят», «копия байт в байт», «каждый вид записи — достаточный признак», «`prepare` не смог сравнить →
  `original` не создан», нечитаемый файл в двух видах (принятый и от 3.8.1).
- Отмена — два теста: брошенная из `restore` пробрасывается уже сегодня (сторож); отмена **после** коммита — `PENDING`.

**Красные доказательства** (снята пометка, код 17.1; `.gate/android-17.1-red.log`)

| Замок | Отказ |
|-------|-------|
| один из двух сборников | восстановлений 2 вместо 1, в каждом вся копия: `Unexpected elements from index 1` |
| пара: второй сборник | оба раза пришла вся копия: `Element differ at index: [0, 1]` |
| сборник появился во время восстановления | `Expected [… "favorite Book-2/1" …] but actual was null` — файл удалён |
| назван только в теге / только в настройках | `Expected ["tag Mine on Book-2/7" …]` / `["priority Book-2=4"] but actual was null` |
| отказ | `expected:<["pending_restore_refused"]> but was:<[]>` |
| запись остатка упала | `expected:<["pending_restore_failed"]> but was:<[]>` |
| не разобрался (принятый; от 3.8.1) | `expected:<["pending_restore_unreadable"]> but was:<[]>`, отложенного файла нет, копия удалена |
| от 3.8.1, записи есть | `List should be empty but has 2 elements` |
| каждый вид записи | `expected:<0> but was:<1>` × 4 |
| от 3.8.1, записей нет | восстановлений 2 вместо 1, в каждом вся копия |
| `installedBooks` бросил | `No exception expected, but a IOException was thrown` |
| диск не читается | файл удалён: `expected:<true> but was:<false>`; ошибок `[]` |
| `prepare` не смог сравнить | `expected:<["pending_restore_failed"]> but was:<[]>` |
| отмена после коммита | в файле вся копия вместо остатка: `Element differ at index: [0…7]` |
| L5: сообщение, причина, `suppressed`, парсер | «маяк» в отправленном; у парсера — `lyric: "маяк of my own words` |

Сторожа, на порче кода 17.1: убрана проверка «сборников нет» → `List should be empty but has 1 elements`; `runCatching` вместо `catchingFailure` →
`Expected exception CancellationException but no exception was thrown`.

Скан `recordError`: 26 мест (пол 15), все метки — литералы.

**Gate** (`.gate/android-17.1.log`, exit=1): detekt, ktlint, компиляция зелёные; красные только Robolectric-классы, тот же набор, что в
`.gate/android-final.log` до этапа. Двух из них нет в `env-failures.txt`: `NestedTransactionCompatModeTest`, `CancellationInsideInstallTest`.

**Выполнимость.** Временная реализация по алгоритму 17.2 (в репозиторий не вошла): все 20 зелёные без правки ожиданий. Её порча ловится: список
сборников после восстановления; файл до восстановления; возврат без `original`; без сверки с базой; всегда остаток; `original` раньше сверки.

**Дыры в алгоритме 17.2** (первые две воспроизведены на временной реализации; замков нет, **нужно решение**)

1. `prepare()` упал (база не ответила) → `original` нет, но `apply()` того же запуска применяет файл от 3.8.1 целиком и откатывает правки. Предложение:
   в `apply()` нет `original` → выйти.
2. Нечитаемая копия А лежит, пришла и применилась копия Б → следующая версия возвращает А поверх Б. Предложение: `accept()` снимает старый
   `unreadable-*` с очереди (переименованием).
3. Признак «просмотр»: сравнивать номер **и** время. По одному номеру неприменённый файл можно принять за применённый. Замок допускает оба варианта.
4. Признак один на весь файл: сборник встал, а проход 3.8.1 по нему не успел → его записи уйдут из очереди (останутся только в `original`).
5. `get<PendingRestore>()` в `PwsComposeApplication` не должен открывать базу (лямбды — лениво), иначе исключение отменит миграцию старой базы.
6. Атомарность `writeDurably` ни один замок L1 не проверяет: нужен свой тест в 17.2.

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

**Заметки исполнителя**

**Статус: done (2026-12-23)**, opus. Не коммичено. Логи: `.gate/android-17.2*.log`. Robolectric (`PendingRestoreAfterInstallTest` с новыми
вызовами, `AppModulesTest`) — «not run», ждёт CI; снимок `PENDING_RESTORE_GOLDEN` не тронут.

*Код:* `PendingRestore.kt`, `BackupSplit.kt` (новый), `PwsBackupAgent.kt`, `BackupManager.kt`, `PwsComposeApplication.kt`, `di/StartupModule.kt`.
*Тесты:* `PendingRestoreTest` — тело отличается от 17.1 только `xtest` → `test` и пометками; заготовки (`Phone`, `OLD_PHONE`…) перенесены в
`PendingRestoreTestSupport.kt`. Новые: `PendingRestoreSafetyTest` (18), `WriteDurablyTest` (3), `BackupSplitTest` (5), `PendingRestoreWiringTest` (3),
`PwsBackupAgentTest` (3), `BackupRestoreRefusedTest` (1). Всё на JVM.

**Решения оркестратора** (закрывают дыры из заметок 17.1)

- **O-17.2-1.** `apply()` ничего не делает, пока рядом нет `original`: `prepare()` упал → файл от 3.8.1 ждёт следующего запуска.
- **O-17.2-2.** Пришла новая копия → всё, что она заслонила бы или перезаписала, остаётся на диске как `pending_user_restore.superseded-<K>.yaml` и
  больше не возвращается: `unreadable-*`, неприменённый файл с другими байтами и прежний `original`.
- **O-17.2-3.** Просмотр — признак «уже применено», только если совпали и номер, и время.
- **O-17.2-4.** Признак — один на весь файл, не на сборник. Принятый остаток: ошибочно отброшенное лежит только в `original`.

**Решения исполнителя** (обратимые)

- **O-17.2-5.** Ещё одно имя — `pending_user_restore.original-next.yaml`. По плану файл становится остатком раньше, чем записан `original`; сбой между ними
  оставил бы на диске только остаток, а следующая сверка нашла бы на телефоне тег из уже применённой части и выбросила бы часть нового сборника. Поэтому
  копия целиком сначала ложится под это имя, а `original` появляется переименованием. Нашёлся `original-next`, и файл уже не равен ему →
  `prepare()` только доделывает переименование.
- **O-17.2-6.** `accept()` прежний файл **копирует** в `superseded`, а не переименовывает: иначе сбой до записи новой копии вынул бы старую из очереди.
  Порядок: новая копия на месте → убрать `unreadable-*` → `original`. Не успел убрать — уберёт `prepare()`: если рядом с `unreadable-*` есть файл, он новее.
- **O-17.2-7.** `Mutex` — один на процесс, а не на экземпляр, и `accept()` тоже под ним: у `onRestore` свой экземпляр.
- **O-17.2-8.** `applyPendingRestoreIfNeeded` и `pendingRestoreFile` убраны; сборка одна — функция `pendingRestore(…)`, ею пользуются `StartupModule` и
  Robolectric-тест. Репозитории приходят лямбдами: `get<PendingRestore>()` базу не открывает.
- **O-17.2-9.** `pending_restore_failed` несёт `stage` = `receive` / `accept` / `prepare` / `apply`; `pending_restore_refused` — секцию.
- **O-17.2-10.** Копия оборвалась раньше `dataSize` → ошибка, файл не создаётся: обрезанный YAML часто разбирается, и половина сошла бы за целое.

**Красные доказательства.** До кода (поведение 17.1 + пустые швы, `.gate/android-17.2-red.log`): 44 из 52 красные, все по смыслу. Порча готового
кода (`.gate/android-17.2-mut-M*.log`), каждую ловит свой тест:

| Порча | Отказ |
|-------|-------|
| `apply()` не смотрит на `original` | «prepare has failed…»: `List should be empty but has 1 elements` |
| `unreadable-*` не убирает никто / только `prepare` | старая копия применилась поверх новой: `Unexpected elements from index 1` / то же, `killed at 1` |
| прежний файл переименован, а не скопирован | `killed at 0`: не применилась ни одна копия |
| прежний файл / прежний `original` перезаписан | `the rest` / `the original`: `expected:<true> but was:<false>` |
| файл, который диск не отдаёт, мешает новой копии | новая не применилась |
| просмотр только по номеру | часть не применилась: `Missing elements from index 0` |
| `original` раньше остатка | `killed at 1`: применилось ещё раз |
| `original` последним, без `original-next` | `right after the kill at 1`: целой копии на диске нет |
| прерванный `prepare` начат заново | часть Book-2 выброшена |
| `accept` без замка; замок на экземпляр | остаток затёр новую копию; одна часть применена дважды |
| нет `NonCancellable` | восстановлено, а в файле вся копия |
| в сборке `NoOpTelemetry` | `expected:<["pending_restore_failed"]> but was:<[]>` |
| `prepare()` после миграции | порядок в `PwsComposeApplication`: `should be sorted` |
| секция не передана; сборники после восстановления; та же версия снова берёт нечитаемый; возврат без `original` | каждая красная |
| `writeDurably` = `writeBytes` (в красном прогоне) | `expected:<old content> but was:<new>` |

`fd.sync()` тестом не покрыт: его отсутствие покажет только отключение питания.

**Остаточные риски** (не закрыты, решать оркестратору)

1. **Признак DS6 смотрит только на часть установленных сборников, а 3.8.1 применяла ещё и тему, и имена всех тегов.** Копия: избранное только в B, тег с
   песнями B, тёмная тема; стоит A. 3.8.1 при каждом запуске ставила тему и приоритет A. После обновления признака в части нет → тема и приоритет A
   вернутся ещё один раз. Имя тега из *всего* файла как признак закрыло бы половину случаев, но это другое правило, чем в плане, и ошибка в нём
   выбросит неприменённое, — не менял.
2. **Отключение питания (не сбой процесса) сразу после коммита.** SQLCipher 4.18.0 открывает WAL с `synchronous=normal` (байткод `SQLiteGlobal`):
   коммит может пропасть, а файл-остаток уже на диске. Часть остаётся только в `original`. DS4 «потеря невозможна» верно для сбоя процесса.
3. **Место кончилось между коммитом и остатком**, или тема не записалась после коммита (R16A-6): часть повторяется при каждом запуске и до 19.3
   (`KeepExisting`) откатывает правки. Повтор закреплён замком L1.
4. **`onRestore` без Koin** (система поднимает процесс без `Application`): отказ `accept` (нет места, копия оборвалась) уходит в `NoOpTelemetry`.

**К сведению.** В `detekt-baseline.xml` и `ktlint-baseline.xml` остались записи про прежний `PwsBackupAgent.kt` — уйдут в 18.2. Новые файлы для таблицы
20.6 и скана L8: `original-next`, `superseded-*`; удаление данных — одно, в `replacePending`. `e2e/scripts/push-pending-restore.js` кладёт файл без
`original`: если его на телефоне ещё нет, приложение сверит файл с базой, как оставленный 3.8.1.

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
**Заметки исполнителя**

**Статус: done (2026-12-23)**. Не коммичено. Логи: `.gate/android-17.3*.log`. На устройстве и в release-сборке **не проверено** (см. «not run»).

*Код:* `telemetry/WithoutMessages.kt` (новый), `telemetry/AppMetricaTelemetry.kt`, `proguard-rules.pro`, `docs/monitoring.md`.
*Тесты:* `TelemetryCarriesNoMessageTest` — только `xtest` → `test` и пометки; новый `WithoutMessagesTest` (6), в `ProguardRulesTest` — проверка `-keepnames`.

**Решения**

- **O-17.3-1.** Падения — `withCrashTransformer`, своего `UncaughtExceptionHandler` нет (значит, и двойных отчётов нет). Байткод 8.5.1:
  `ICrashTransformer.process(Throwable): Throwable` (`null` — не отправлять); `e2.uncaughtException` → `w6` → `Kh`, и `v6.a` вызывает `process`
  **до** сборки отчёта из класса, сообщения, стека, причин и `suppressed` (`do.a`). `activate` ставит этот обработчик сразу, в своём потоке
  (`y1.a` → `t0.a` → `Ab.a`), и первый поставленный остаётся. Раньше нас его мог бы поставить только `AppMetricaLibraryAdapter` — ни одна
  зависимость к AppMetrica не обращается. **После обновления SDK это перепроверить.**
- **O-17.3-2.** ANR несут только стеки потоков, нативные падения — без Java-сообщений (и модуль для них не подключён): преобразовывать нечего.
- **O-17.3-3.** Отчёт несёт класс-обёртку `MessagelessThrowable`, настоящий класс — в сообщении (полным именем).
- **O-17.3-4.** Код SQLite берётся только у классов с `SQL` в имени (своём или родителя) и только в двух известных форматах.
- **O-17.3-5.** Подключение трансформера держит скан исходника: построить `AppMetricaConfig` на JVM нельзя (`TextUtils not mocked`).

**Другие пути** (проверены, чинить нечего): `log` получает только две константы из ядра; атрибуты и параметры событий — id, числа и константы;
сообщения (`BackupRestoreRefused`, `IllegalStateException(state.message)`, `describe()`) попадают в телеметрию только через `recordError`.
`Timber` сажает дерево только в debug и никуда не отправляет.

**Красные доказательства** (`.gate/android-17.3-mut.log`): убраны `withCrashTransformer` и вызов в `recordError` → красные 4 теста L5 и скан падений.

**Not run — проверка владельцем на debug-сборке** (нужен `appmetrica.apiKey`)

1. `./gradlew :app-compose:installRuDebug`; пройти первый запуск, Настройки → Приватность → включить отправку (в debug выключена).
2. Падение без правки кода: при открытом приложении `adb shell am crash com.alelk.pws.pwapp`; открыть приложение снова и не закрывать минуту.
3. Пойманная ошибка: выгрузить копию с правленой песней, вписать в её текст «маяк», обрезать файл сразу после этого слова, импортировать.
4. Смотреть **в консоли AppMetrica** (отчёты приходят не сразу). Падение: исключение `…telemetry.MessagelessThrowable`, сообщение — имя класса,
   нет `shell-induced crash`. Ошибка `backup_import_failed`: нет «маяка» ни в сообщении, ни в причинах, стек на месте.
   `adb logcat` доказательством не служит: `AndroidRuntime` печатает исходное исключение локально, а SDK содержимое отчёта может не писать.
5. Release: R8 с `-keepnames` не запускался; после сборки проверить в `mapping.txt`, что классы `*Exception` не переименованы.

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
**Заметки исполнителя**

**Статус: done (2026-12-23)**. Не коммичено. Логи: `.gate/android-17.4*.log`. Robolectric-тест старой базы здесь не запускался
(см. «not run»).

*Код:* `ThemePreferences.kt`, `openReadOnlyDatabase.kt`.
*Тесты:* `architecture/DamagedFileHandlersTest` (3, скан на JVM), `AppSettingsCorruptionTest` (1, JVM), `DamagedLegacyDatabaseTest`
(2, Robolectric, `:data:db-android`).

**Решения**

- **O-17.4-1.** Проверка `app-settings` — обычный JVM-тест, а не Robolectric: настоящий делегат хранилища работает от `ContextWrapper`
  с временной папкой. Идёт и здесь, и в CI. Делегат один на процесс: второй тест без Robolectric открывать его не должен.
- **O-17.4-2.** Скан перечисляет все DataStore с признаком «есть обработчик» (точное равенство): новое хранилище требует решения.
  Так же перечислены открытия базы системным драйвером; `openOrCreateDatabase` запрещён.
- **O-17.4-3.** SQLCipher ничего не требует: его обработчик по умолчанию сразу выходит, когда в библиотеке есть шифрование
  (`DefaultDatabaseErrorHandler.onCorruption` → `hasCodec()` → `return`, байткод 4.18.0), а `SupportHelper` передаёт ему `null`,
  то есть `pws.db` тоже не удаляется.

**Красные доказательства** (`.gate/android-17.4-red.log`, до исправления)

| Замок | Отказ |
|-------|-------|
| `app-settings` из нулей | `CorruptionException` ← `InvalidProtocolBufferException` |
| скан хранилищ | `missing: [(app-settings, true)]` |
| скан открытий базы | `(openReadOnlyDatabase.kt, false)` |

**Not run.** `DamagedLegacyDatabaseTest` (Robolectric не работает в песочнице): только скомпилирован, **красное доказательство не
получено**. Проверить в CI или на macOS: `./gradlew :data:db-android:testRuDebugUnitTest --tests '*DamagedLegacyDatabaseTest'` —
зелёный; убрать `keepDamagedFile` из `openDatabase` — оба сценария красные (файла нет). Способ порчи (страница таблицы
`favorites` из `0xFF`) проверен на настольном SQLite: схема читается, `favorites` — `database disk image is malformed`.

---

## Приёмка шага

| Что | Ожидается |
|-----|-----------|
| `grep -rn "PENDING(17" app-compose/src` | пусто |
| `grep -n "delete()\|runCatching" …/PwsBackupAgent.kt` | пусто |
| тестов в `PendingRestoreTest` | ≥ 12, пара к каждому запрету |
| ручная проверка мины (README §5) | пройдена владельцем |
| обновление 3.8.1 → новая сборка на телефоне, где стоит **часть** сборников старой копии | правки, сделанные в 3.8.1 после последнего запуска, на месте; после установки недостающего сборника его избранное появилось |
