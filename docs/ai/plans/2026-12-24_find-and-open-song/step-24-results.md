---
status: todo
owner: Alex
updated: 2026-12-24
related: [ README.md, findings.md, search_prototype.py ]
---

# Шаг 24. Выдача: песня находится и стоит первой

**Цель.** `SearchQualityReport` с `PWS_SEARCH_STRICT=1` — зелёный (README §3), а на экранах ещё ничего не меняли.

**Репозиторий** — pws-core. Пути ниже: `DBR` = `data/db-room/src/commonMain/kotlin/io/github/alelk/pws/database`,
`RR` = `data/repo-room/src/commonMain/kotlin/io/github/alelk/pws/data/repository/room/song`; тесты — рядом, в `src/jvmTest` и `src/commonTest`.

**Опорные скиллы:** `the-mine-and-locks`, `kotlin-testing-strategy`, `room-local-persistence` (24.4).

**Общее для этапов.** Правила — в `search_prototype.py`; если Kotlin и прототип отвечают по-разному, прав прототип, пока в заметках не доказано
обратное. После каждого этапа, кроме 24.1, — замер (README §7.4) и таблица в заметках. Где что в прототипе:

| Правило | Прототип | Куда в Kotlin |
|---------|----------|---------------|
| пять запросов (DF2, DF3) | `term`, `expressions` | `DBR/search/FtsQuery.kt` |
| ярусы (DF4) | `rank`, `run_at`, `anywhere`, `HEADING` | `RR/searchRanking.kt` (новый) |
| основы (DF5) | `ENDINGS`, `stem` | `RR/wordForms.kt` (новый) |
| похожие слова (DF7) | `similar`, `distance` | `RR/typoCorrection.kt` (новый) |
| порядок действий (DF2, DF5–DF7) | `Search.__call__` | `RR/SongSearch.kt` (новый), его зовёт `SongSearchRepositoryImpl` |

---

## Этап 24.1 — Замки · модель: opus

**Прочитать:** README §5; `SearchGoldenSetTest`, `RepoRoomTestSupport.kt` (`inMemoryPwsDb`), `SongSearchSchemaSqliteTest`, `FtsQueryPropertyTest`,
`RoomSongSearchContractTest`; скилл `the-mine-and-locks`.

**Работа.** Только тесты.

1. **`SearchManySongsTest`** (`:data:repo-room`, jvmTest) — искусственный корпус, один на класс: 6 сборников с `priority` 60, 50 … 10, вставленных **в
   порядке возрастания** приоритета, и 400 песен-помех: слова из общего запаса («великий», «бог», «господь», «слава»…) вразброс, у каждой
   второй — 2–6 сборников. Тексты придумать, из базы не брать. К ним — именованные песни, по одной на ярус 0–7 для запроса «великий бог», и
   ещё одна, где слова стоят только в строке «Припев».
   - L2: порядок именованных песен = порядок ярусов; при равном ярусе — целые слова, priority, длина названия, id (по одной паре на правило);
   - L3: `limit = 10` → ровно 10 разных песен; песня в шести сборниках — одна;
   - L4 (зелёный сторож): для 30 запросов из 1–4 слов корпуса, у которых сегодня ≤ 50 песен, множество «сегодня» (прямой SQL «все слова») ⊆ новое;
   - L5: сборники песни — по убыванию priority;
   - L8: запрос с опечаткой → `Similar`; точный и похожий вместе → точный выше;
   - DF5, DF6, DF9: по одному примеру и по одной паре «так не надо» («мир» не превращается в «мирный» выше точного «мир»; «ПВ» без числа — обычный поиск).
2. **L6** в `SongSearchSchemaSqliteTest`: удалить только `songs_fts_words` → `ensure()` создаёт его и **не** выполняет `REBUILD`. Как увидеть перестройку: до вызова
   испортить индекс одной строкой (`INSERT INTO songs_fts(docid, name) VALUES (999999, 'маяк')`) — маяк обязан остаться. Второй вызов — `false`
   и без записи. Модуля `fts4aux` нет (соединение-обёртка, которая бросает на `USING fts4aux`) → `ensure()` не бросает.
3. **L7** в `FtsQueryPropertyTest`: для любого ввода все пять выражений выполняются в `MATCH`. Отдельно `AND`, `OR`, `NOT`, `NEAR`, `NEAR/3` прописными:
   в выражениях без кавычек слово обязано быть **строчным**, иначе это оператор.
4. `RoomSongSearchContractTest`: `PendingMode.Skip` → `Enforce` — тоже под 24.2.

Замки под будущий код — `xtest("PENDING(24.2) …")`; чего нет в типах (`match`, словарь) — читать по имени или через маленький шов внутри теста, чтобы компилировалось.

**Готово, когда:** каждый красный замок показан красным на сегодняшнем коде по смыслу (строка в заметках), L4 зелёный, gate зелёный.

**Заметки исполнителя:** done, 2026-12-24. Код приложения не менялся: только тесты в `:data:db-room` и `:data:repo-room` (jvmTest). Gate зелёный — `.gate/core-24.1.log`.

*Красное на сегодняшнем коде* (все `PENDING` включены; `.gate/core-24.1-red.log`):

| Замок | Этап | Падение сегодня |
|-------|------|-----------------|
| L2 ярусы 0–7 | 24.2 | ждали `1008, 1007 … 1002`, пришло `1003, 1006, 1007, 1008, 12, 24…`; ярусов 3, 4, 6, 7 в ответе нет |
| L2 слова только в строке-заголовке | 24.2 | песни 1009 нет в ответе |
| L2 название из двух самых частых слов | 24.2 | первая 1000 («Слава даёт Господь»), ждали 1010 |
| L2 целые слова / priority / длина / id / «мир» и «мирный» | 24.2 | в каждой из пяти пар порядок обратный |
| L3 `limit = 10` | 24.2 | 7 песен вместо 10 |
| L3 песня в шести сборниках, `limit = 3` | 24.2 | 3 сборника вместо 6 |
| L4 с пределом приложения (50) | 24.2 | часть песен потеряна («лилия», «жизнь поб»…) |
| L5 сборники по priority | 24.2 | `10 … 60` вместо `60 … 10` |
| L7 пять выражений; `AND`…`NEAR/3` — слова | 24.2 | 1 выражение вместо 5 |
| L8 без опечатки → `Exact` | 24.2 | песня та, `match` нет (`null`) |
| Контракт порта, `bookId` | 24.2 | `[1, 2]` вместо `[1]` |
| DF5 форма слова; DF6 одно слово перепутано | 24.3 | пустой ответ |
| L8 точная выше похожей | 24.3 | похожей в ответе нет |
| L8 опечатка → `Similar` | 24.4 | пустой ответ |
| L6 нет только словаря; словарь после перестройки; нет `fts4aux` | 24.4 | словаря 0 вместо 1; попыток создать его 0 вместо 1 |
| DF9 номер со знаком (5 видов), «ПВ 12», «12 пв», «пв 3300 12» | 24.5 | вместо песен с номером 12 — поиск по тексту или пусто |

*Красное на плохой реализации* (временные правки кода, убраны; `.gate/core-24.1-scaffold-naive.log`) — там, где сегодня «нет объекта» или замок зелёный:

- L4: слово ищется только целиком → потеряны «кед», «лил», «песнь вел»…
- L6: словарь добавлен в `expectedObjects` → `ensure()` вернул `true` (перестройка); без перехвата → `no such module: fts4aux`.
- L7: слова не строчные → `malformed MATCH expression: [СЛАВА* NEAR/5 OR NEAR/5 БОЖЕ*]`. Роняет именно `OR`: у `AND`, `NOT`, `NEAR` звёздочка вплотную, и это уже не операторы.

*Зелёное на верной:* L6 и L7 — на временном черновике (`.gate/core-24.1-scaffold-correct.log`); запросы L2, L8, DF5, DF6 — на `search_prototype.py` с тем же корпусом:
порядок, ярусы и сдвиги совпали; 3000 случайных запросов вида L4 — потерь нет. DF9 (номера) и порядок сборников прототип не умеет — эти ожидания выведены только из DF8, DF9.

*Числа корпуса:* 400 помех + 29 именованных, половина помех в 2–6 сборниках; «господь слава» есть больше чем в 120 песнях, «великий бог» — в 42.

*Решения:*

- **O-24.1-1.** «Слова только в строке „Припев“» — строка `Припев:великий-бог`: `HEADING` прототипа считает её заголовком целиком, индекс видит три слова. Строка
  «Припев: Великий Бог» заголовком **не** считается, там ярус 4.
- **O-24.1-2.** L4 — два теста. Зелёный сторож просит 300 строк (50 песен × 6 сборников): сегодня предел считает строки, и с 50 он был бы красным. Рядом — тот же
  набор с пределом 50, `PENDING(24.2)`.
- **O-24.1-3.** В запросах L4 нет слов из 1–2 букв: по DF3 такое слово в середине ищется целиком, то есть находит **меньше**, чем сегодня. Это решение плана, не потеря.
- **O-24.1-4.** Этапы: формы и «без одного слова» — `PENDING(24.3)`, опечатка и L6 — `24.4`, номера — `24.5`.
- **O-24.1-5.** Имена тестов — только ASCII: `«»`, `–`, `№` в имени роняют отчёт Gradle в песочнице (`Malformed input or input contains unmappable characters`).

*Что включать:* `xtest(` → `test(`, в `FtsQueryPropertyTest` — убрать `.config(enabled = false)`. 24.2 меняет ещё тело `candidateExpressions` (шов L7) и `PendingMode.Skip` →
`Enforce` в `RoomSongSearchContractTest`. `match` читается по имени (`matchName()`), после 24.2 можно заменить на поле. Удаляя `buildFtsPrefixQuery`, заменить шов до удаления.

---

## Этап 24.2 — Кандидаты, порядок, предел в песнях · модель: opus

**Прочитать:** `DBR/song/SongDaoBase.kt` (`findBySongNumber`, `findBySongText`), `DBR/search/FtsQuery.kt`, `RR/SongSearchRepositoryImpl.kt`, `RR/searchGrouping.kt`,
`RR/SnippetBuilder.kt`, `domain/…/song/{model/SongSearchSuggestion,repository/SongSearchRepository,usecase/SearchSongSuggestionsUseCase}.kt`,
`InMemorySongSearchRepository`; прототип, строки `expressions` … `ranked`.

**Работа.**

1. `:domain`: `enum class SearchMatch { Exact, Similar }`; `SongSearchSuggestion.match: SearchMatch = SearchMatch.Exact`; `limit` по умолчанию 50 в порте и в use case; KDoc —
   «не больше `limit` **песен**», порядок (DF4, DF10), сбой (DF11). DTO и маппинг API не трогать.
2. `FtsQuery.kt`: `buildFtsCandidateQueries(tokens): List<FtsCandidateQuery>` (выражение + «короткие названия вперёд»). Слова — строчные. `buildFtsPrefixQuery` остаётся,
   если нужен хоть кому-то ещё; нет — удалить с тестами, которые проверяли только его.
3. `SongDaoBase.kt`, все с `@SkipQueryVerification`, как у `findBySongText`:
   - `findCandidatesByTitle(match, bookId, limit): List<SongId>` — `JOIN songs`, `ORDER BY length(name), id`;
   - `findCandidates(match, bookId, limit): List<SongId>` — без `ORDER BY`;
   - `getSearchTexts(ids): List<SongTextRow(id, name, lyric)>` и `getSearchBooks(ids): List<SongBookRow(songId, bookId, number, shortName, priority)>` —
     одним запросом на все песни; `IN` больше 900 — кусками;
   - видимость сборника и `bookId` — внутри `EXISTS`. `findBySongText` и `SongTextHitEntity` удалить;
     тесты, которые их зовут, перевести на `findCandidates` с теми же ожиданиями: `BookVisibilitySqlParityTest`, `CancellationInsideTransactionTest`, `SongSearchIndexTest`,
     `Migration15To16Test`, `BookLibraryUseCasesTest` и `SearchSchemaAndroidTest` (pws-android, Robolectric: здесь только компиляция).
   В `EXISTS` при `bookId` проверяется **этот** сборник: `(:bookId IS NULL OR sn.book_id = :bookId)`.
4. `searchRanking.kt`: чистые `internal fun rankOf(words, title, lines): Rank(tier, wholeWords)` и компаратор. Слова текста — `searchTokenRanges` + `lowercase()`
   после `SearchTextNormalizer`. Разбор текста одной песни — один раз за запрос (дальше его берут 24.3 и 24.4).
5. `SongSearch.kt`: `suspend fun find(query, bookId, limit): List<Found(songId, tier)>`. Репозиторий делает из них подсказки: сниппет по словам запроса, сборники по
   DF8. `search(searchQuery)` — тот же порядок, `rank` и `hasMore` как были.
6. DF11: убрать `catch` в `findByText`; событие `song_text_search_failed` уходит вместе с ним — о сбое сообщает экран (`search_failed`).
7. Номера: `findBySongNumber` остаётся, но `limit` — по песням, `bookId` учитывается.
8. Включить замки `PENDING(24.2)`; `InMemorySongSearchRepository` — `match`, предел по песням, `bookId`; ранжирование фейк не повторяет.

**Ловушки.**
- Порядок строк `IN (…)` не задан: после `getSearchTexts` порядок — только из компаратора.
- `lowercase()` — без локали; сравнение id — по числу.
- Корутину отменяют на каждой букве: между пятью запросами — точки отмены есть сами (suspend-запросы Room), в цикле ранжирования — `ensureActive()`.
- `SearchGoldenSetTest`: ни одно ожидание не меняется.

**Проверки:** замки 24.2; `SearchGoldenSetTest`, `SongSearchRepositoryImplTest`, `RoomSongSearchContractTest`; gate обоих репозиториев; замер.
**Готово, когда:** «2 первых слова» ≤ 2 %, «3 слова из середины» ≤ 1 %, «припев» ≤ 2 % не найдено; медиана ≤ 15 мс; тесты зелёные. Опечатки и формы ещё красные.
**Коммит:** `feat(search): find songs by their first words and rank them by where the words stand`

**Заметки исполнителя:** —

---

## Этап 24.3 — Формы слов и «без одного слова» · модель: sonnet

**Прочитать:** заметки 24.2; прототип: `ENDINGS`, `stem`, блоки DF5 и DF6 в `Search.__call__`.

**Работа.**

1. `wordForms.kt`: `internal fun stemOf(word: String): String`. Список окончаний — в **свёрнутом** алфавите (`ы→и`, `э→е`, `ё→е`): перенести дословно. Число не трогать.
2. В `SongSearch`: после точных — запрос по основам, если песен меньше `limit` (DF5); затем «без одного слова», если нет уверенного ответа и слов ≥ 3 (DF6, `NEAR/3`).
   Песня, которая уже есть, второй раз не добавляется и ярус не меняет.
3. `Similar` — ярус ≥ 20 (DF10): форма слова остаётся `Exact`.
4. Тесты `stemOf`: 15–20 слов ru и uk, в том числе короткие (не режутся), «слава/славе/славой» → одна основа, «бог» и «боги» — разные.

**Проверки:** `PENDING(24.3)` включены; `SearchGoldenSetTest` без правок ожиданий (если множество выросло за счёт форм — `waiting` с примером, не правка); замер.
**Готово, когда:** «в другой форме» ≤ 7 %, «одно перепутано» ≤ 12 % не найдено; остальные строки не хуже, чем после 24.2.
**Коммит:** `feat(search): find a song by another form of a word and without a mistaken word`

**Заметки исполнителя:** —

---

## Этап 24.4 — Словарь индекса и опечатки · модель: opus

**Прочитать:** `DBR/search/SongSearchSchema.kt`, `DBR/PwsSchema.kt`, `SongSearchSchemaSqliteTest`, `Migration15To16Test`; в pws-android — `SearchSchemaAndroidTest`; прототип: `similar`, `distance`, блок DF7.

**Работа.**

1. `SongSearchSchema`: `WORDS_TABLE = "songs_fts_words"`, `createWords = "CREATE VIRTUAL TABLE $WORDS_TABLE USING fts4aux($FTS_TABLE)"`. **Не** добавлять в
   `expectedObjects`: любое отличие там ведёт к перестройке индекса у каждого пользователя. Отдельная `ensureWords(connection): Boolean` — вызывается из `ensure()` последней:
   есть и SQL совпадает → ничего; иначе `DROP TABLE IF EXISTS` + `CREATE`.
2. Сбой создания словаря не мешает открыть базу: `ensureWords` ловит исключение и возвращает `false`, `ensure()` по-прежнему возвращает `true` только при перестройке индекса.
   Молча это не пропадает: первое же чтение отсутствующего словаря падает, `SongSearch` ловит **только** его и один раз за процесс шлёт non-fatal `search_words_unavailable`
   (класс исключения, без текста запроса); ответ — без исправления опечаток.
3. `recreate()`: словарь удаляется **до** `songs_fts` и создаётся после: без индекса он отвечает «SQL logic error» (проверено).
4. `SongDaoBase`: `wordKnown(match): Boolean` и `getIndexWords(from, to): List<WordRow(term, documents)>` — `WHERE col = '*' AND term BETWEEN :from AND :to`; сравнение `BETWEEN` — по
   байтам UTF-8, верхняя граница — первая буква + `\uffff`.
5. `typoCorrection.kt`: расстояние OSA с порогом и выбор трёх лучших: ближе → чаще → по алфавиту. В `SongSearch` — блок DF7.
6. Словарь читается только когда нужен, по одной букве (до 7 тысяч слов, ≈ 5 мс); между запросами не кэшируется. Незнакомых слов два и больше — словарь не нужен вовсе
   (DF7): так худший случай — около 40 запросов к базе, а не 120. Тест: три незнакомых слова → словарь не читали, ответ пуст.

**Ловушки.** Читающие соединения Room — `query_only`: создавать словарь при чтении нельзя (проверено). `MIGRATION_15_16` зовёт `recreate()` внутри своей транзакции: словарь
создаётся и там.

**Проверки:** L6, `PENDING(24.4)`; база файлом: создать → закрыть → открыть → `ensure()` = `false`, словарь на месте; ожидания `Migration15To16Test` не меняются; gate **обоих** репозиториев; строгий замер.
**Готово, когда:** `PWS_SEARCH_STRICT=1` зелёный на всех сборниках и на одном ПВ-3300 (`… $DB one 150 --export …`); медиана ≤ 20 мс, 95 % ≤ 80 мс.
**Not run:** SQLCipher на телефоне (в CLI 4.13 словарь на зашифрованной копии работает — findings §3), Robolectric `SearchSchemaAndroidTest`.
**Коммит:** `feat(search): suggest similar songs when a word is misspelled`

**Заметки исполнителя:** —

---

## Этап 24.5 — Номер, набранный по-человечески · модель: sonnet

**Прочитать:** заметки 24.2; `SongDaoBase.findBySongNumber`.

**Работа.** `RR/songNumberQuery.kt`: чистая `parseNumberQuery(text): NumberQuery?` — `Plain(number)` или `InBook(prefix, number)`.

| Ввод | Что это |
|------|---------|
| `12`, ` 12 `, `№12`, `№ 12`, `N12`, `#12`, `12.`, `12а`, `12 б` | `Plain(12)` |
| `ПВ 12`, `пв12`, `ПВ № 12`, `12 пв` | `InBook("пв", 12)` |
| `пв 3300 12`, `ПВ-3300 № 12` | `InBook("пв3300", 12)` |
| `песнь возрождения 12` | `InBook("песньвозрождения", 12)` |
| `пс 23`, `псалом 23` | `InBook(…)`; подошло имя — номер первым, потом обычный поиск |
| `п 12` (меньше двух букв), `12345`, `0`, `три 16` без такого сборника | обычный поиск |

`пв12`: буквы и цифры в одном слове разделяются на границе. Неоднозначное «пв 3300» — число 3300 в сборниках на «пв», а не «сборник без номера». Имя сборника — `display_short_name` и
`display_name`, свёрнутые, строчные, только буквы и цифры, сравнение по началу; только включённые сборники. Подсказки по номеру — `Exact`.

**Проверки:** таблица целиком — тест разбора; тест репозитория: «ПВ 12» даёт номера 12 сборников «ПВ-…» по priority, за ними — обычный поиск, без повторов; `PENDING(24.5)` включены; замер не
изменился; `grep -rn "PENDING(24\." --include=*.kt .` — пусто.
**Коммит:** `feat(search): understand a song number written with its songbook`

**Заметки исполнителя:** —

---

## Этап 24.6 — Эмулятор: обновление и словарь на настоящем SQLCipher · модель: sonnet

**Репозиторий** — pws-android. **Прочитать:** `e2e/scripts/run-compose.sh`, `e2e/config/compose.env`, `e2e/flows/compose/{18-home-search-suggestions,17-backup-restore}.yaml`; скилл `android-e2e-testing`.

**Почему.** Вторую мину (README §5) JVM-тесты не видят: в них нет SQLCipher. Эмулятор, запущенный на Mac, отсюда доступен — но там же виден и телефон владельца, а `run-compose.sh` берёт
**первое** устройство и при неудачной установке удаляет приложение вместе с данными.

**Работа.** Пункты 1–2 делаются всегда, 3 — если `adb devices -l` показывает `emulator-…`.

1. `run-compose.sh` не может тронуть настоящий телефон:
   - без параметра берётся только `emulator-…`, телефон — лишь по явному `--device <serial>`; выбранный serial — в `ANDROID_SERIAL`, чтобы его получили все вызовы `adb`, и в `maestro --device`;
   - установка не удалась: на эмуляторе — удалить и поставить заново, как сейчас; на телефоне — ошибка и выход. `uninstall` и `pm clear` (`--clean`, поток 17) на телефоне не вызываются никогда;
   - задана `ANDROID_ADB_SERVER_ADDRESS` → `maestro --host "$ANDROID_ADB_SERVER_ADDRESS"`: сам он эту переменную не читает (`--port` не указывать).

   Проверка без устройства: подставные `adb` и `maestro` в `PATH`, которые пишут свои вызовы в файл. Случаи: подключён только телефон → отказ; телефон и эмулятор → выбран эмулятор; `--device`
   с телефоном и неудачной установкой → выход с ошибкой. Ни в одном нет `uninstall` и `pm clear` для телефона. До правки второй случай показать красным.
2. Поток `20-search-misspelled.yaml`: на «Доме» набрать слово с одной опечаткой → видна `home-suggestion-0`. Запрос — в `compose.env`, слово — из названия песни встроенного сборника `uk`.
3. На эмуляторе, только `adb -s emulator-…`:
   - поставить сборку «до плана» — `.gate/apk-before/uk-debug.apk` (сборники внутри, та же отладочная подпись), пройти онбординг, дождаться сборников, добавить песню в избранное;
   - поверх поставить новую (`install -r`, `/home/agent/gradle-out/build/app-compose/outputs/apk/uk/debug/app-compose-uk-debug.apk`), запустить дважды: песни и избранное на месте;
   - потоки 18 и 20 — зелёные; в `adb logcat -d` нет `search_words_unavailable`, `SQLiteException`, `FATAL EXCEPTION`.

**Эмулятора нет** → пункт 3 — «not run» в заметках и в §12.2; оркестратор проверяет ещё раз перед 27.3. Установка поверх отказала по подписи (песочница другая) → собрать «до плана» заново не
пытаться, пройти пункт 3 на чистой установке и написать об этом.
**Документы:** `e2e/README.md` и строка E2E в `AGENTS.md`: предупреждение про телефон заменить новым правилом.
**Коммит:** `test(e2e): never touch a real phone and search with a misspelled word`

**Заметки исполнителя:** —
