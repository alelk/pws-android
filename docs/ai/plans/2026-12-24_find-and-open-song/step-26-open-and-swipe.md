---
status: todo
owner: Alex
updated: 2026-12-24
related: [ README.md, findings.md ]
---

# Шаг 26. Открыть и листать

**Цель.** Песня открывается без лишнего чтения базы, соседние листаются без скелета, прокрутка не прыгает, прыжок по номеру попадает куда сказано.

**Репозиторий** — pws-core. `F` = `features/src/commonMain/kotlin/io/github/alelk/pws/features`, `S` = `F/song/detail`. От шагов 24–25 не зависит.

**Опорные скиллы:** `voyager-navigation`, `compose-multiplatform-ui`, `kotlin-testing-strategy`.

---

## Этап 26.1 — Список сборника без текстов · модель: sonnet

**Прочитать:** `SongNumberDao.kt` (конец файла), `SongNumberWithSongEntity.kt`, `SongRepositoryImpl.observeAllInBook`, `ObserveBookWithSongsUseCase`, `ObserveBookSongsUseCase`; тест
`SongRepositoryImplTest` и контракт порта в `domain-test-fixtures/…/contract/SongPorts.kt`.

**Почему.** `getBookSongsByBookIdFlow` через `@Relation` читает строки `songs` целиком. Для ПВ-3300 это 3,6 МБ текстов вместо 0,17 МБ названий, и так при открытии сборника, **каждой песни из него** (список нужен пейджеру) и после
каждой записи в `songs`.

**Работа.**

1. Замок L12, `BookSongsProjectionTest` (`:data:repo-room`, jvmTest): результат `observeAllInBook` для книги из 50 песен равен ожидаемому (номер → `SongSummary` со всеми полями, порядок по номеру); и в SQL запроса нет `lyric` —
   проверить по аннотации/исходнику DAO, как это делают соседние сканы. Второе — красное сегодня.
2. Проекция `BookSongRow(number, songId, version, locale, name, edited)`: `SELECT … FROM song_numbers sn JOIN songs s ON s.id = sn.song_id WHERE sn.book_id = :bookId ORDER BY sn.number`. `SongNumberWithSongEntity` удалить, если больше не нужен.
3. `distinctUntilChanged()` на списке: запись в `songs`, которая его не меняет (правка текста), не пересобирает экран. Тест: правка `lyric` — нового значения нет, правка `name` — есть.
4. Замер «до/после» на настоящей базе — разовый, в заметки (JVM, ПВ-3300).

**Проверки:** L12; `Room…Contract`-тесты; gate обоих репозиториев.
**Коммит:** `perf(songs): read the song list of a book without the lyrics`

**Заметки исполнителя:** 2026-12-25, done (кроме коммита).

- Список сборника — `getBookSongsByBookIdFlow` → `BookSongRow` (join без `lyric`); `SongNumberWithSongEntity` и его записи в baseline'ах `:data:db-room` удалены. `observeAllInBook` — с `distinctUntilChanged()`. Схема Room не менялась.
- O-26.1-1: `BookSongRow` лежит в `SongNumberDao.kt`: отдельный файл в пакете `song_number` потребовал бы новой записи в baseline (инвариант 8).
- O-26.1-2: L12 смотрит не на текст запроса, а на столбцы всех statement'ов, которые Room готовит на драйвере: в старом `SELECT * FROM song_numbers` + `@Relation` слова `lyric` не было, скан аннотации был бы зелёным и на нём.
- Красное на коде до правки (`.gate/core-26.1-red.log`, pws-core): `@Relation` → «should not contain element "lyric"»; без `distinctUntilChanged` правка текста → «Expected null but actual was [названия]». Тест «тот же список по номерам» — сторож, зелёный до и после.
- Замер: JVM, ПВ-3300 (3300 песен; строки `pws.3.0.0.db` перенесены в новую базу v16), `observeAllInBook(…).first()`, медиана из 40 прогонов после 20 прогревочных: **12,3 → 3,2 мс**. Тексты этих песен — 3,61 МБ, названия — 0,17 МБ. На устройстве не мерилось. Временный тест замера удалён.

---

## Этап 26.2 — Соседние страницы готовы · модель: opus

**Прочитать:** `S/SongDetailStateHolder.kt` целиком, `S/{SongDetailUiState,SongDetailScreenModel}.kt`, `S/SongDetailScreen.kt` (`SongDetailPager`), `SongDetailScreenModelTest`.

**Работа.**

1. L13 — до кода, в `SongDetailScreenModelTest`: соседняя песня → в `state` ни одного `Loading`; дальняя (через 10) → `Loading`, затем `Content`; избранное, теги, ссылки и карточка пожертвования — своей песни, а не соседней;
   быстро 5 → 6 → 7 → 6 — в конце песня 6, и просмотр записан только у той, где задержались 5 секунд.
2. `SongTarget.InBook`: окно из текущей песни и по одной с каждой стороны. На каждую — своя `Job`, которая складывает `SongDetailUiState.Content` в `pages: StateFlow<Map<SongNumberId, Content>>`. Окно сдвинулось — отменяются только ушедшие,
   оставшиеся **не перезапускаются**; из `pages` уходит то, что вне окна.
3. `state` = страница текущей песни или `Loading`. Песни нет в базе → `Error` только у неё. Всё, что меняет `Content` (карточка пожертвования, `updateContent`), меняет страницу текущей песни в `pages`.
4. Экран: `SongDetailPager` берёт для каждой страницы `pages[id] ?: Loading`; отдельные параметры `isFavorite`, `songTags`, `references`, `referenceBookContexts` исчезают — всё это уже есть в `Content`. `displayContextOverride` остаётся для страницы без данных.
5. Нажатия (избранное, теги, правка) относятся к **текущей** песне: на соседней странице, видимой краем, они недоступны.

**Можно изменить** тест «onPageChanged switches to the new song: Loading then Content» — теперь это два теста из п. 1. Остальные ожидания — нет.
**Ловушки.** Список сборника приходит позже первой песни: окно пересчитывается, первая страница не перезапускается. `ObserveTagsForSong` и `loadReferences` — по три раза вместо одного: это нормально, но не на каждую букву и не на каждый кадр.
`SongTarget.Standalone` (песня без сборника) не меняется.

**Проверки:** L13 и весь `SongDetail*Test`; галерея `song-*` без отличий; gate.
**Коммит:** `fix(song): show the next song at once when the page is turned`

**Заметки исполнителя:** —

---

## Этап 26.3 — Прокрутка и прыжок по номеру · модель: opus

**Прочитать:** `S/SongDetailScreen.kt`, `S/SongPager.kt` и её `mobileMain` / `skikoMain`, `S/SongLyricView.kt` (`LazyColumn`), `JumpToNumberSheet`.

**Работа.**

1. **Прокрутка (DF24).** Пока список сборника не пришёл, показан `SongDetailContent`, потом — `SongDetailPager`: новый `LazyColumn` и прокрутка с начала. Положение поднять на экран: `LazyListState` на `SongNumberId` (карта в `remember`, хранятся
   песни окна), передаётся вниз до `LazyColumn`. Новая песня открывается с начала; вернулся на соседнюю — там, где был.
2. **Не делать** «пейджер с одной страницей, который потом вырастет», даже с ключами: `Pager` ищет ключ только рядом с текущим номером, песня № 1700 не найдётся, на кадр покажется № 1, и `onPageChanged(0)` переключит модель на чужую песню.
3. **Страница — по id.** `currentPage` вычисляется как место `currentSongNumberId` в списке. Список изменился (обновили сборник, пока песня открыта) — та же песня на новом месте. Два встречных `LaunchedEffect` («страница → модель» и «модель → страница»)
   не должны спорить: модель узнаёт только о перелистывании человеком (жест, кнопки, стрелки).
4. **Прыжок по номеру** сейчас кладёт ещё один `SongDetailScreen`. Если номер — у песни, с которой листание начали, ключ экрана тот же, модель общая: на экране ничего не меняется, а «Назад» надо жать дважды (воспроизведено, findings §4). Теперь прыжок внутри
   сборника листает пейджер (`onPageChanged(target)`) и нового экрана не создаёт. Ключ `SongDetailScreen` и `SongDetailBySongIdScreen` — свой у каждого открытия, потому
   что по ссылкам из песен можно вернуться к той же песне: `override val key: ScreenKey = uniqueScreenKey`. **Именно присваивание, не `get()`**: функция Voyager каждый раз возвращает новый
   случайный ключ, и с `get()` экран терял бы модель при каждой перерисовке. Текст ключа никто не читает (аналитика берёт имя класса).
5. Тесты: модель — «открыть 5, перелистать до 100, прыжок на 5 → песня 5»; экран — `ImageComposeScene` с `HorizontalPager` не обязателен, но если делаешь, образец — галерея. Проверка прокрутки руками — в списке владельца (step-27).

**Проверки:** тесты; `:features:compileKotlinJs` и `compileAndroidMain` (входят в gate) — `SongPager` есть на трёх платформах; галерея; gate.
**Коммит:** `fix(song): keep the place in the text and jump to a number without opening the song twice`

**Заметки исполнителя:** —

---

## Этап 26.4 — Экран не гаснет на песне · модель: sonnet

**Прочитать:** `F/app/AppRoot.kt` (`onKeepScreenOnChanged`), `S/SongDetailScreen.kt`, `S/SongDetailBySongIdScreen.kt`; `MainActivity.setKeepScreenOn` (pws-android) — не менять.

**Работа.** `AppRoot` сообщает оболочке `настройка || песня просит`. «Песня просит» — держатель в `CompositionLocal`; экран песни (оба варианта) просит на 10 минут при открытии и при каждой смене песни, отпускает при уходе с экрана. Время — параметр, в тесте виртуальное.
Настройка включена — ведёт себя как раньше: не гаснет нигде.

**Проверки:** тест держателя: открыли → да; прошло 10 минут → нет; перелистали → снова да; ушли → нет; настройка включена → всегда да; два экрана подряд — уход верхнего не гасит нижний раньше срока. Gate обоих репозиториев.
**Документ:** `pws-core/docs` или `AGENTS.md`, если там описана настройка «не выключать экран».
**Коммит:** `feat(song): keep the screen on for ten minutes while a song is open`

**Заметки исполнителя:** —
