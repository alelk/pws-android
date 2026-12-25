# Политика конфиденциальности · Privacy Policy

**Приложение:** P&W Songs (Песнь Возрождения / Псалмоспіви) — Android
**Разработчик:** Alex Elkin · alelkdev@gmail.com
**Действует с:** 2026-08-07 · **Последнее обновление:** 2026-12-25

> Этот документ — единственный источник правды для формулировок в Google Play Data Safety и в
> карточке RuStore. Любое изменение здесь должно быть отражено в декларациях магазинов (и наоборот),
> иначе приложение может быть отклонено при ревью.

---

## Русская версия

### 1. Что приложение НЕ собирает

Приложение **никогда** не передаёт разработчику или в аналитику и не хранит на серверах разработчика:

- тексты песен и ваши правки песен;
- избранное, историю просмотров, теги и заметки;
- поисковые запросы (ни текст, ни его фрагменты);
- имя, email, телефон, адрес, контакты, геолокацию, рекламные идентификаторы;
- содержимое файлов резервных копий.

Ваши данные хранятся **на вашем устройстве**: в зашифрованной базе данных и в копиях (файлы YAML) в
закрытой папке приложения, которые приложение не шифрует, — страховочной копии и копии, ожидающей
установки своих сборников. С устройства они уходят так:

- если на телефоне включено резервное копирование Android, копия ваших данных (избранное, история,
  теги, правки песен, порядок сборников, тема) отправляется в облачную копию Android — обычно в вашу
  учётную запись Google;
- при переносе данных на новый телефон средствами Android незашифрованные приложением копии могут
  перейти на него (зашифрованная база не переносится);
- когда вы сами экспортируете резервную копию или делитесь песней.

### 2. Что приложение собирает

Для диагностики ошибок и понимания того, какими функциями пользуются, приложение отправляет:

| Категория | Что именно | Зачем |
|---|---|---|
| Отчёты о сбоях | стек вызовов падения, ANR (зависание), пойманные («не фатальные») ошибки | быстро находить и исправлять баги |
| Технические данные устройства | модель, версия Android, язык интерфейса, версия приложения, вариант сборки (`ru`/`uk`/`full`/`rustore`) | понять, на каких устройствах и версиях воспроизводится проблема |
| Продуктовые события | факт открытия экрана, открытия песни, выполнения поиска (**сам текст запроса не передаётся**: только его длина, число результатов, в каком поле искали, точные или похожие песни нашлись, успех и время поиска), установки/обновления/удаления сборника, завершения первого запуска, показа пейволла и результата покупки, восстановления из резервной копии (**только числа записей** и откуда копия), отказа при открытии базы данных и «начать заново» (причина, исход и номер запуска) | понимать, какие функции нужны пользователям |
| Идентификаторы установки | обезличенный идентификатор устройства/установки, IP-адрес при передаче | связать события одной установки; техническая необходимость передачи данных |

Идентификатор установки и IP делают эти данные **псевдонимными персональными данными**, а не
полностью анонимными — поэтому мы раскрываем сбор явно, независимо от формулировки «анонимная
статистика».

Данные **не продаются** и не передаются третьим лицам для рекламы или профилирования.

### 3. Кто обрабатывает данные

Обработчик — **ООО «ЯНДЕКС»** (сервис **AppMetrica**), выступающий как поставщик услуг аналитики и
crash-репортинга по нашему поручению. Первичное хранение данных пользователей из России
осуществляется на серверах на территории Российской Федерации (требование 152-ФЗ). Передача данных
шифруется (HTTPS).

Документы AppMetrica: <https://appmetrica.yandex.ru/docs/>

### 4. Правовое основание

- **Отчёты о сбоях** — законный интерес разработчика в обеспечении работоспособности и безопасности
  приложения (для пользователей ЕС — ст. 6(1)(f) GDPR).
- **Продуктовая аналитика** — согласие: при первом запуске приложение показывает, что именно
  собирается, с переключателем (включён по умолчанию); отзывается в один тап (см. §5).
- Для пользователей из России обработка ведётся в соответствии с Федеральным законом № 152-ФЗ
  «О персональных данных».

### 5. Когда мы спрашиваем и как отказаться

**При первом запуске** на экране выбора сборника показывается, что собирается, с переключателем
«Отправлять отчёты о сбоях и статистику использования». До того, как вы уйдёте с этого экрана,
**не отправляется ничего**. Снимите отметку — и сбор не начнётся.

**В любой момент: Настройки → Приватность** — тот же переключатель. После выключения приложение
немедленно прекращает передачу отчётов о сбоях и продуктовых событий. Все функции приложения
продолжают работать без ограничений.

Если приложение обновлено с более ранней версии (экран первого запуска уже пройден) или сборник
встроен в саму сборку, экран первого запуска не показывается — сбор включён по умолчанию и
выключается тем же переключателем в настройках.

Отладочные (debug) сборки по умолчанию **ничего не отправляют**.

### 6. Сроки хранения

Отчёты о сбоях и продуктовые события хранятся в AppMetrica в соответствии с политикой хранения
сервиса и используются только в агрегированном виде для диагностики и улучшения приложения.

### 7. Дети

Приложение не предназначено специально для детей младше 13 лет и не собирает данные, позволяющие
идентифицировать ребёнка.

### 8. Ваши права

Вы вправе запросить сведения об обработке ваших данных, их удаление или ограничение обработки.
Обращайтесь: **alelkdev@gmail.com**. Так как данные псевдонимны, для обработки запроса может
потребоваться идентификатор установки (Настройки → О приложении).

### 9. Изменения политики

Существенные изменения будут отражены в этом документе с обновлением даты и, при необходимости, в
описании обновления в магазине приложений.

---

## English version

### 1. What the app does NOT collect

The app **never** transmits to the developer or to analytics, and never stores on the developer's
servers: song texts and your edits, favourites, view history, tags, notes, search query text, your
name, email, phone number, address, contacts, location, advertising identifiers, or the contents of
backup files.

Your data is kept **on your device**: in an encrypted database, and in copies (YAML files) in the
app's private folder that the app does not encrypt — a safety copy, and a copy that waits for its
songbooks to be installed. It leaves the device in these ways:

- if Android backup is turned on, a copy of your data (favourites, history, tags, song edits,
  songbook order, theme) goes to the Android cloud backup — usually in your Google account;
- when you move to a new phone with Android's data transfer, the copies that the app does not
  encrypt may move with it (the encrypted database does not);
- when you export a backup or share a song yourself.

### 2. What the app collects

- **Crash reports** — crash stack traces, ANRs, and caught ("non-fatal") errors.
- **Device technical data** — model, Android version, UI language, app version, build flavor
  (`ru`/`uk`/`full`/`rustore`).
- **Product events** — screen views, song opened, search performed (**never the query text**: only its
  length, the number of results, which search field was used, whether exact or similar songs were found, success and how long it took), songbook installed/updated/removed, first-launch onboarding
  completed, restore from a backup (record counts and where the copy came from only), failure to open
  the app's database and "start afresh" (reason, outcome and attempt number), paywall or "Pro — coming soon" message shown (which
  feature), purchase outcome, the kind
  of Pro status found on the device (e.g. "lifetime", "none" — no dates or purchase ids), and counts
  of records carried over from a previous app version's database (numbers only, never the records).
- **Installation identifiers** — a pseudonymous device/installation id, and the IP address inherent
  to any network request.

Because of the installation identifier and IP address, this data is **pseudonymous personal data**,
not fully anonymous data — which is why collection is disclosed explicitly. The data is **not sold**
and is not shared with third parties for advertising or profiling.

### 3. Processor

Data is processed by **Yandex LLC** through the **AppMetrica** service, acting as our analytics and
crash-reporting service provider. Data from Russian users is primarily stored on servers located in
the Russian Federation (Federal Law 152-FZ). Data is encrypted in transit (HTTPS).

### 4. Legal basis

Crash reporting relies on the developer's legitimate interest in keeping the app functional and
secure (GDPR Art. 6(1)(f)). Product analytics relies on consent: the first-launch screen states what
is collected and carries a default-on checkbox, and consent can be withdrawn at any time (§5).

### 5. When we ask, and how to opt out

**On first launch** the songbook-selection screen states what is collected and shows a "Send crash
reports and usage statistics" checkbox. **Nothing is transmitted until you leave that screen** —
clear the checkbox and collection never starts.

**At any time: Settings → Privacy** — the same switch. Transmission of crash reports and product
events stops immediately; every app feature keeps working.

If the app was updated from an earlier version (the first-launch screen is already behind you), or
the build ships with a bundled songbook, that screen is not shown — collection is on by default and
is turned off with the same switch in settings.

Debug builds send nothing by default.

### 6. Contact

**alelkdev@gmail.com** — for questions, data access requests, or deletion requests.

---

Last reviewed: 2026-12-24
