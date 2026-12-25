---
status: stable           # done
owner: Alex
updated: 2026-12-25
related: [ README.md, findings.md, step-24-results.md ]
---

# Шаг 25. Экраны поиска: ответ есть всегда

**Цель.** На «Доме», в окне номера и на вкладке «Поиск» человек видит одно и то же: ход поиска, результаты, «Похожие песни», «не найдено» или ошибку с повтором.

**Репозиторий** — pws-core, `:features`. `F` = `features/src/commonMain/kotlin/io/github/alelk/pws/features`, тесты — `features/src/jvmTest/…`.

**Опорные скиллы:** `compose-multiplatform-ui`, `voyager-navigation`, `ui-wording-discipline` (25.3), `kotlin-testing-strategy` (25.1).

**До первого этапа** оркестратор снимает «до»: `./gradlew --offline :features:renderGallery -Pgallery.out=$PWD/.gate/gallery-before`. После 25.2, 25.3 и 25.4 — `gallery-after`;
глазами сравниваются `home-*`, `search-*` и новые записи, светлая и тёмная тема. Картинки в git не кладутся.

---

## Этап 25.1 — Один класс живого поиска · модель: sonnet

**Прочитать:** `F/search/{SearchScreenModel,SearchUiState}.kt`, `F/home/{HomeScreenModel,HomeUiState}.kt`, `F/di/FeaturesModule.kt` (строки с этими моделями), тесты `SearchScreenModelTest`,
`HomeScreenModelTest`; `domain/…/telemetry/TelemetryEvent.kt`; `pws-android/docs/monitoring.md` §2.

**Работа.** Сначала `LiveSearchTest` (L9–L11, красные на копии сегодняшней логики — «что сломал» в заметках), потом класс:

```kotlin
/** What one search field shows. [items] answer [answered]; they stay on screen while the next answer is on its way. */
@Immutable
data class LiveSearchState(
  val query: String = "",
  val answered: String = "",
  val items: List<SearchSuggestion> = emptyList(),
  val phase: Phase = Phase.Idle,
) {
  enum class Phase { Idle, Searching, Answered, Failed }

  /** Nothing is found for exactly what is in the field now. */
  val nothingFound: Boolean get() = phase == Phase.Answered && items.isEmpty()
}

class LiveSearch(scope: CoroutineScope, source: String, debounce: Duration, telemetry: Telemetry, find: suspend (String) -> Either<DomainError, List<SongSearchSuggestion>>) {
  val state: StateFlow<LiveSearchState>
  fun onQueryChange(text: String)
  fun retry()
  /** Waits for the answer to the query of this moment; null when the query changed meanwhile, the search failed or nothing is found. */
  suspend fun firstAnswer(): SearchSuggestion?
}
```

Правила — без `Flow.debounce` и `distinctUntilChanged`, одна `Job`:

| Событие | Что происходит |
|---------|----------------|
| новый текст, не пустой | прежняя работа отменена; `phase = Searching`, `items` остаются; через `debounce` — поиск |
| текст (без крайних пробелов) = `answered` и последний ответ удачный | сразу `Answered`, без нового поиска и события |
| пустой текст | работа отменена, `Idle`, `items` пусты |
| ответ пришёл | `Answered`, `answered` = запрос; событие `search` |
| `Left` или исключение | `Failed`, `items` пусты; событие с `result = error`; исключение — ещё `recordError("search_failed")`. `CancellationException` — наружу |
| `retry()` | поиск того же текста сразу, без паузы |

`debounce`: слова — 300 мс, номер — 200 мс, как сейчас. Событие `search` (DF21): `query_length`, `result_count`, `result`, `source`, `kind`, `duration_ms`; `kind` — по первому результату. Значения `source` и `kind` —
константы рядом с `TelemetryResult`. Отменённый поиск события не шлёт.

Модели: `SearchScreenModel` держит один `LiveSearch` и отдаёт его `state`; `SearchUiState` исчезает. `HomeScreenModel` держит два, `HomeUiState.Content` получает `search: LiveSearchState` и `number: LiveSearchState`
вместо шести полей; `combine` сводит типизированные потоки, а не `Array<Any?>`. `toUi()` — одна, общая. Предел 15 у номера убран (DF1). `HomeScreenModel` получает `Telemetry` через DI.
`UiMessage.SearchFailed` — уже есть, но никем не используется: текст ошибки поиска — он (сейчас человек видит «Ошибка: » с пустым хвостом).

**Проверки:** L9–L11; существующие тесты моделей переписаны под `LiveSearchState` с теми же смыслами (список «было → стало» — в заметках, ни один не удалён молча); `grep -rn "\.debounce(" F` — пусто; gate.
**Документ:** `pws-android/docs/monitoring.md` §2 — новые поля `search`.
**Коммит:** `fix(search): stop the endless spinner, one live search behind every search field` + в pws-android `docs(monitoring): …`

**Заметки исполнителя (25.1, 2026-12-25):** `LiveSearch` и `LiveSearchState` — `F/search/LiveSearch.kt`; в `HomeScreenModel` два, в `SearchScreenModel` один.

**Замки красные** — `LiveSearchTest` на копии сегодняшней логики (`debounce` + `distinctUntilChanged`, `firstAnswer` = первая строка на экране, в событии ещё ключ `query`
с текстом запроса), все 11 тестов упали: L9 → `phase` остался `Searching` после «а», «аб», «а»; L10 → вернулась `song 1` вместо `song 12`; L11 → ключ `query` вне списка
и текст запроса в значении. На настоящем классе зелёные.

**Решения.**
- **O-25.1-1.** `query_length` — длина текста без крайних пробелов (того, что ищется); раньше — вместе с пробелами.
- **O-25.1-2.** При сбое `kind = none`, `result_count = -1` (как было).
- **O-25.1-3.** Заменённый поиск, который не отменился вовремя, ничего не показывает и не шлёт (`ensureActive` после ответа).
- **O-25.1-4.** Экраны изменены только чтобы читать новое состояние: чипы, `SearchResultsScreen` и поведение «Дома» — 25.2. Под полем вкладки «Поиск» решает частный
  `SearchBody` (анимация — на смену вида, а не на каждую букву); 25.2 заменит его на `LiveSearchContent`. Удалён `SearchResultsList`: без `SearchUiState.Results` его никто не звал.
- **O-25.1-5.** Baseline'ы `features`: сдвинуты номера строк, у `SearchContent` новая подпись, две записи убраны (`SearchResultsList`, `TooGenericExceptionCaught` модели поиска).

**Тесты «было → стало»** (ни один не удалён):
- поиск: `Idle` при пустом → `LiveSearchState(query = "   ")`; «Loading → Suggestions» → `Searching → Answered`; «Error state» → `Failed`; «ClearQuery: Idle и пустой `query`» →
  `LiveSearchState()`; в тесте события добавлен `source = tab`;
- «Дом»: `searchQuery` / `numberQuery` → `search.query` / `number.query`; `searchSuggestions` / `numberSuggestions` → `….items`; `isSearching = true` → `phase = Searching`;
  `false` → `Idle` (пусто), `Answered` (после ответа), `Failed` (сбой); предел номера `15` → `50` (DF1).

**Для следующих этапов.** `firstAnswer()` готов, окно номера его ещё не зовёт («Готово» — 25.4). Сбой поиска на «Доме» и в окне номера пока выглядит как пустота
(25.2, 25.4); на вкладке — «search_error_title» и в заголовке, и в тексте, без «Повторить» (25.2). Галерея `search-results` сейчас совпадает с `search-suggestions`.

---

## Этап 25.2 — «Дом» и вкладка «Поиск» отвечают всегда · модель: sonnet

**Прочитать:** `F/home/HomeScreen.kt`, `F/search/SearchScreen.kt`, `F/components/{HomeSearch,StateContent}.kt`, `OnTabReselected` в `F/components/NavigationBar.kt`; галерея `HomeLibraryGalleryEntries`, `SearchGalleryEntries`.

**Работа.**

1. Общий `F/search/LiveSearchContent.kt` — что показать под полем, для обоих экранов: `Searching` без результатов → строка загрузки; результаты есть → список (крутилка только в поле);
   `nothingFound` → `SearchEmptyContent(query)`; `Failed` → `ErrorContent` с `search_error_title` и `onRetry`. Полки и «недавние» на «Доме» при непустом запросе скрыты, как сейчас.
2. «Дом» (DF15): открытие песни запрос **не** стирает. `OnTabReselected(Home)`: запрос не пуст → стереть; пуст → прокрутить вверх, как сейчас.
3. Вкладка «Поиск»: `requestFocus()` — только при пустом запросе (DF16); `OnTabReselected(Search)`: стереть запрос и дать фокус полю. «Отмена» работает как раньше.
4. Удалить чипы и `SearchScope` (DF17), строки `search_scope_*` в четырёх локалях.
5. Удалить мёртвое (DF17): `SearchResultsScreen`, `SharedScreens.SearchResults` и регистрацию, `SearchResultsList`. Проверить `grep -rn "SearchResults\b" pws-core pws-android --include=*.kt`: остаться может только
   доменное `SongSearchResult`.
6. Галерея: записи `home-search-empty`, `home-search-failed`, `home-searching-with-old-results`, `search-failed`, `search-empty` — из `LiveSearchState`.

**Ловушка.** «Дом» — `LazyVerticalGrid`: `EmptyContent` и `ErrorContent` просят `fillMaxSize()`, внутри `item` высота бесконечна. Дать им обычную высоту, а не менять компоненты для остальных экранов.

**Проверки:** метки E2E (README §6.6) на месте — ими живут потоки `08`, `11`, `15`, `18` и `_helpers/open-song-1-via-search.yaml` в `pws-android/e2e/flows/compose`; `ResourceKeysParityTest`, `ScreenFileSizeTest`, `NoHardcodedUiStringsTest`; картинки до/после просмотрены; gate.
**Коммит:** `feat(search): say when nothing is found or the search has failed, and keep the query on the home screen`

**Заметки исполнителя (25.2, 2026-12-25):** что под полем, решает `LiveSearchState.body()` в `F/search/SearchBody.kt`; `LiveSearchContent` (`LiveSearchContent.kt`) рисует загрузку, «не найдено» и сбой
с «Повторить», список результатов и вид пустого поля — у экрана. Чипы, `search_scope_*`, `SearchResultsScreen`, `SharedScreens.SearchResults` удалены.

**Замок** — `LiveSearchBodyTest` (6 тестов). Сломал `body()` на «идёт поиск → загрузка, пусто → не найдено по тексту в поле» → упали «прежние результаты остаются» и
«не найдено — для того, что искали». Возврат запроса на «Дом», фокус (DF16) и повторное касание вкладки тестами не закрыты (UI-тестов в `features` нет) — прогон на устройстве.

**Решения.**
- **O-25.2-1.** Новый ответ показывается с первой строки (`ScrollToTopOnNewAnswer`): прежние результаты остаются на экране, и `LazyColumn` удерживал бы по ключу прежнюю
  верхнюю строку, пряча лучшие над ней. Возврат из песни прокрутку не трогает.
- **O-25.2-2.** У `SearchField` появился `isLoading`: на вкладке крутилки в поле не было.
- **O-25.2-3.** `OnTabReselected` зовёт последнюю лямбду (`rememberUpdatedState`): иначе «Дом» видел бы запрос первой композиции и никогда его не стирал.
- **O-25.2-4.** Сбой — только заголовок `search_error_title` и «Повторить» (текст был тем же самым). `search_loading` — подпись крутилки для TalkBack.
- **O-25.2-5.** `EmptyContent` и `ErrorContent` не менялись: в `item` сетки высота не ограничена, `fillMaxSize()` её не растягивает (картинки `home-search-empty`, `-failed`).

**Галерея:** добавлены `home-search-empty`, `home-search-failed`, `home-searching-with-old-results`; `search-error` → `search-failed`; `search-results` (копия `search-suggestions`) убрана.

**Gate:** pws-core зелёный (`.gate/core-25.2.log`); pws-android — `OK`, not run 27 классов (`.gate/android-25.2.log`). В baseline'ах `features` сдвинуты номера строк и подписи
`HomeContent`, `SearchContent`, `SearchField`; новых записей нет. Метки E2E не менялись, сами потоки не запускались.

---

## Этап 25.3 — Одна строка результата и «Похожие песни» · модель: sonnet

**Прочитать:** `SearchSuggestionItem` (`SearchScreen.kt`), `SearchSuggestionRow` (`HomeSearch.kt`), `NumberSuggestionItem` (`NumberInputModal.kt`), `SearchSuggestion` и `BookReferenceUi`; `NumberBadge` (`SongListItem.kt`).

**Работа.**

1. `F/components/SearchResultRow.kt` вместо трёх строк. Слева — номер в первом сборнике, в рамке, которая **растёт** с текстом: четыре цифры при масштабе шрифта 2,0 не обрезаются
   (`widthIn`/`heightIn`, а не `size(40.dp)`); так же поправить `NumberBadge`. Песня без сборника — значок ноты.
2. Название — до двух строк. Под ним сборники (DF18), одна строка с многоточием. Чистая функция `booksLine(references): String` с тестом:

   | Сборники (по priority) | Строка |
   |---|---|
   | ПВ-3300 № 45 | `ПВ-3300` |
   | ПВ-3300 № 45, ПВ-2001 № 45 | `ПВ-3300 · ПВ-2001` |
   | ПВ-3300 № 45, ПВ-2001 № 12 | `ПВ-3300 · ПВ-2001 № 12` |

   Знак номера — ресурс `song_number_label`, не литерал. Отрывок текста с подсветкой — третьей строкой, как сейчас.
3. `SearchSuggestion.similar: Boolean` из `match`. Перед первым похожим — заголовок `search_similar_title` с `heading()`: «Похожие песни», «Схожі пісні», «Similar songs», «Podobne pieśni». Только если похожие есть.
4. Удалить `booksByNumber`, `booksDisplayText`, `booksDisplayTextForNumber`, `primarySongNumber`, если их больше никто не зовёт.
5. TalkBack: строка читается одним элементом — «название, номер, сборники»; номер не читается дважды.
6. Галерея: `search-similar`, `search-long-title`, `search-row-large-font` (масштаб 2,0, номер 3300).

**Проверки:** тест `booksLine`; метки `home-suggestion-N`, `song-suggestion-N`, `number-suggestion-N` передаются снаружи; ратчеты `DpLiteralRatchet`, `MaterialThemeRatchet` не выросли; картинки; gate.
**Коммит:** `feat(search): one result row with every songbook of the song, similar songs under their own title`

**Заметки исполнителя (25.3, 2026-12-25):** одна строка на все три места — `SearchResultItem` (`F/components/SearchResultRow.kt`): заголовок «Похожие песни» перед первым
похожим и сама строка. `SearchSuggestion.similar` берётся из `match`. Удалены `SearchSuggestionItem`, `SearchSuggestionRow`, `NumberSuggestionItem`, `booksByNumber`,
`booksDisplayText`, `booksDisplayTextForNumber`, `primarySongNumber`.

**Замки красные** — `BooksLineTest` (5) на копии прежней логики (сборники только первого, если номера разные; разделитель « | »): упали 3 — «один после другого», «свой номер
у другого», «порядок сборников»; «один сборник» и «вне сборников» зелёные и там. `LiveSearchTest` «похожее помечено» — без `similar = …` в `toUi()` получено `[false, false]`.
Заголовок, перенос названия и рамка номера проверены только картинками.

**Решения.**
- **O-25.3-1.** TalkBack читает «название, номер песни N, сборники»; отрывок текста не читается — этап называет три части.
- **O-25.3-2.** Заголовок рисуется внутри элемента списка первой похожей песни (в `Column`: сетка иначе наложила бы его на строку) — ключи и метки не меняются.
- **O-25.3-3.** У песни вне сборников значок ноты занимает место рамки номера: названия стоят в одну колонку.
- **O-25.3-4.** `NumberBadge`: не меньше 40 dp, растёт с текстом, боковой отступ 2 dp — при обычном шрифте вид прежний.
- **O-25.3-5.** В окне номера видны все сборники (было три), строкой с многоточием.

**Не видели:** окно номера (это шторка, в галерее её нет) и TalkBack — прогон на устройстве; потоки e2e не запускались (ищут по меткам, метки прежние).
**Вне объёма:** при масштабе шрифта 2,0 запрос в поле вкладки «Поиск» обрезан кнопками «123», «×» и «Отмена» (`search-row-large-font`).

**Галерея:** `search-similar`, `search-long-title`, `search-row-large-font`, `home-search-similar`.
**Gate:** pws-core зелёный (`.gate/core-25.3.log`); pws-android — `OK`, not run 27 классов (`.gate/android-25.3.log`). Из detekt-baseline убраны две записи, в ktlint-baseline сдвинуты номера строк.

---

## Этап 25.4 — Номер: «Готово» и «Перейти к номеру» · модель: sonnet

**Прочитать:** `F/components/NumberInputModal.kt`, место вызова в `HomeScreen.kt`, `F/book/songs/BookSongsScreen.kt` (диалог), `JumpToNumberSheet` в `F/song/detail/SongDetailSheets.kt` — образец ответа под полем; `EffectsChannelTest`.

**Работа.**

1. Окно номера: `onDone` → событие модели `NumberSubmitted` → `number.firstAnswer()` → эффект `OpenSong(suggestion)` (Channel + `receiveAsFlow`, как в остальных моделях). Ответа нет — окно остаётся,
   под полем — «не найдено» или ошибка. Пока ответ ждут, второе «Готово» ничего не запускает.
2. Прежние результаты на экране, пока ищется новый номер, — бледнее и **не нажимаются**: иначе палец попадёт в песню прошлого номера.
3. «Перейти к номеру» в списке сборника: номера нет → диалог открыт, под полем `book_songs_go_to_number_not_found` с **настоящим** номером (сейчас `replace("0", …)` портит и сам номер); ошибка пропадает при вводе.
   `SnackbarHostState`, который никто не показывает, удалить.
4. Тест модели: «1», «12», «Готово» до ответа → открыта песня № 12 (L10 на уровне экрана); «Готово» при пустом ответе → эффекта нет.

**Проверки:** тесты; `grep -rn 'replace("0"' F` — пусто; картинка диалога с ошибкой в галерее; gate; `grep -rn "PENDING(25\." --include=*.kt .` — пусто.
**Коммит:** `fix(search): open the song of the number that was typed and answer when a songbook has no such number`

**Заметки исполнителя (25.4, 2026-12-25):** «Готово» → `HomeEvent.NumberSubmitted` → `number.firstAnswer()` → `HomeEffect.OpenSong`. Окно номера получает `LiveSearchState`;
его содержимое — `NumberInputContent` (для галереи и теста). «Перейти к номеру» отвечает под полем, `SnackbarHostState` удалён.

**Замки красные.**
- `HomeScreenModelTest`, «Готово» берёт первую строку на экране → L10: `song 1` вместо `song 12`; ещё два теста — пусто вместо `song 12`.
- Там же, убрана проверка «ответ уже ждут» → второе «Готово»: `[song 12, song 12]`.
- `NumberSheetTapTest` (нажатия по отрисованному окну), снят `enabled = enabled` → песня прошлого номера открылась.
- «Номера нет → диалог открыт с настоящим номером» тестом не закрыто: картинка `book-go-to-number-missing` (105) и `grep 'replace("0"'`.

**Решения.**
- **O-25.4-1.** При сбое поиска по номеру в окне — тот же `ErrorContent` с «Повторить», что на других экранах (`HomeEvent.NumberRetried`), подсказка под полем пуста.
- **O-25.4-2.** Эффект открытия при уже закрытом окне отбрасывается: песня не открывается без просьбы.
- **O-25.4-3.** «Не нажимаются» — `SearchResultItem(enabled = false)` и прозрачность 0.38 на весь список.
- **O-25.4-4.** «Не найдено» в диалоге сборника пропадает при любом изменении номера и переживает поворот (`rememberSaveable`).

**Не видели:** шторку с клавиатурой на телефоне (влезает ли «Повторить» над клавиатурой), «Готово» и диалог — прогон на устройстве; e2e не запускались (метки прежние).

**Галерея:** `number-sheet-results`, `-old-results`, `-not-found`, `-failed`, `book-go-to-number-missing`.
**Gate:** pws-core зелёный (`.gate/core-25.4.log`); pws-android — `OK`, not run 27 классов (`.gate/android-25.4.log`). В baseline'ах `features` сдвинуты строки и подписи `HomeContent`;
записи `NumberInputModal.kt` из ktlint-baseline убраны (вместо них `@file:Suppress`).
