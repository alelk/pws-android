#!/usr/bin/env python3
"""Образец поиска для плана 2026-12-24_find-and-open-song: правила выдачи (DF1–DF9) и измерение на настоящих сборниках.

Это спецификация, а не код приложения: по ней пишется Kotlin (шаг 24), ею же проверяют числа из findings.md.

  python3 search_prototype.py <база.db> [all|one|three] [сколько песен в выборке]   — таблица «сейчас / новый»
  python3 search_prototype.py <база.db> all --ask "как ты велик"                    — выдача на один запрос
  python3 search_prototype.py <база.db> [all|one|three] [N] --export вопросы.tsv      — те же вопросы для SearchQualityReport (pws-core)
  … --seed 7                                                                        — другая случайная выборка

База — незашифрованная, из pws-v2x-library-manager (app/generated-db/ru/pws.3.0.0.db). Скрипт работает с копией во временном
каталоге, саму базу не меняет. Нужен только Python 3; с пакетом pymorphy3 добавляется проверка на формах слов.
"""
import os, random, re, shutil, sqlite3, sys, tempfile, time

# ── как в приложении: SearchTextNormalizer, FtsQuery.kt, SongSearchSchema ─────────────────────────────────────────────────
FOLD = {'ґ': 'г', 'Ґ': 'Г', 'є': 'е', 'Є': 'Е', 'ї': 'и', 'Ї': 'И', 'і': 'и', 'І': 'И', 'ё': 'е', 'Ё': 'Е', 'ы': 'и', 'Ы': 'И',
        'э': 'е', 'Э': 'Е', "'": '', '\u2019': '', '\u2018': '', '\u02bc': '', '`': '', '\u00b4': '', '\u0301': ''}
COLUMNS = ["name", "author", "translator", "composer", "bibleref", "lyric"]


def tokens(text, limit=10 ** 6):
    text = ''.join(FOLD.get(c, c) for c in text)
    return [m.lower() for m in re.findall(r'[^\W_]+', text)][:limit]


# ── DF2–DF3. Кандидаты: пять запросов к songs_fts, от самого уверенного к самому общему ──────────────────────────────────
PER_QUERY, ENOUGH, SHOWN = 100, 120, 50


def term(words, i):
    """Слово ищется по началу; короткое (1–2 буквы) в середине запроса — сначала целиком: «о» — это слово «о», а не всё на «о»."""
    return words[i] + ('*' if len(words[i]) > 2 or i == len(words) - 1 else '')


def expressions(t):
    e = [('"^' + ' '.join(t) + '"', True), (' '.join('name:' + x for x in t), True)]  # True: короткие названия вперёд
    if len(t) > 1:
        e += [('"' + ' '.join(t) + '"', False), (' NEAR/5 '.join(t), False)]
    return e + [(' '.join(f'"{x}"' for x in t), False)]


CANDIDATES = """SELECT s.docid FROM songs_fts s {join} WHERE songs_fts MATCH ? AND EXISTS (SELECT 1 FROM song_numbers sn
  JOIN book_statistic bs ON bs.id = sn.book_id WHERE sn.song_id = s.docid AND bs.priority > 0) {order} LIMIT ?"""
BY_NAME = CANDIDATES.format(join="JOIN songs so ON so.id = s.docid", order="ORDER BY length(so.name), so.id")
AS_IS = CANDIDATES.format(join="", order="")

# ── DF5. Основа слова: отрезать самое длинное окончание, оставив не меньше четырёх букв (алфавит уже свёрнут: ы→и, э→е) ──
ENDINGS = sorted("иями ями ами иях ях ах иям ям ам ием ем ом им ого его ому ему ими их ой ей ий ии ия ие ию ая яя ое ее ую юю ею "
                 "ою ов ев ишь ешь ет ит ут ют ат ят ла ло ли ти ть и а я о е у ю ь й".split(), key=len, reverse=True)


def stem(word, keep=4):
    if word.isdigit():
        return word
    for e in ENDINGS:
        if word.endswith(e) and len(word) - len(e) >= keep:
            return word[:-len(e)]
    return word


# ── DF4. Порядок: ярус → сколько слов совпало целиком → сборник с большим priority → короче название → id ────────────────
HEADING = re.compile(r'^\s*(\d+[.)]?|(припев|приспив|приспів|куплет|chorus|verse|bridge)\S*(\s*\d+)?\s*[.:]?)\s*$', re.I)


def run_at(words, text, i):
    """Слова запроса подряд с места i: сколько совпало целиком, или -1."""
    whole = 0
    for k, w in enumerate(words):
        if i + k >= len(text) or not text[i + k].startswith(w):
            return -1
        whole += text[i + k] == w
    return whole


def anywhere(words, text):
    """Все слова запроса в любом порядке: сколько совпало целиком, или -1."""
    whole = 0
    for w in words:
        if w in text:
            whole += 1
        elif not any(t.startswith(w) for t in text):
            return -1
    return whole


def rank(words, name, lines):
    at_start = run_at(words, name, 0)
    if at_start == len(words) == len(name):
        return 0, 0  # название целиком
    if at_start >= 0:
        return 1, -at_start  # название начинается так
    inside = max((run_at(words, name, i) for i in range(1, len(name))), default=-1)
    if inside >= 0:
        return 2, -inside  # подряд внутри названия
    if len(words) > 1:
        best = max((run_at(words, l, 0) for l in lines), default=-1)
        if best >= 0:
            return 3, -best  # с этого начинается строка
        best = max((run_at(words, l, i) for l in lines for i in range(1, len(l))), default=-1)
        if best >= 0:
            return 4, -best  # подряд внутри строки
    best = anywhere(words, name)
    if best >= 0:
        return 5, -best  # все слова в названии
    best = max((anywhere(words, l) for l in lines), default=-1)
    return (6, -best) if best >= 0 else (7, 0)  # все слова в одной строке / где угодно


CONFIDENT = 4  # ярусы 0–4: слова стоят подряд
FORMS, NEAR = 10, 20  # сдвиг яруса: другие формы слов; похожее


class Search:
    def __init__(self, db):
        self.db, self.texts, self.queries = db, {}, 0
        self.priority = dict(db.execute("SELECT sn.song_id, max(bs.priority) FROM song_numbers sn JOIN book_statistic bs ON bs.id = sn.book_id GROUP BY 1"))

    def sql(self, statement, args):
        self.queries += 1
        return self.db.execute(statement, args).fetchall()

    def text(self, song):
        if song not in self.texts:
            name, lyric = self.db.execute("SELECT name, lyric FROM songs WHERE id = ?", (song,)).fetchone()
            self.texts[song] = tokens(name), [tokens(l) for l in lyric.splitlines() if not HEADING.match(l)]
        return self.texts[song]

    def candidates(self, words):
        found = {}
        self.ask(expressions([term(words, i) for i in range(len(words))]), found)
        return found

    def by_start(self, words, found):
        """Песен мало, а внутри запроса есть короткое слово — добавить те, где и оно только начало слова: «хр воскрес», «ещ одна гора».
        Самый общий вопрос охватывает остальные четыре: они нужны, только если его ответ не поместился."""
        if len(found) < SHOWN and any(len(w) <= 2 for w in words[:-1]):
            *surer, widest = expressions([w + '*' for w in words])
            if self.ask([widest], found) == PER_QUERY:
                more = {}  # свой счёт до ENOUGH: лучшие места не должны зависеть от того, сколько уже найдено
                self.ask(surer, more)
                found.update(more)
        return found

    def ask(self, questions, found):
        """Добавляет ответы к found, пока там меньше ENOUGH песен; возвращает размер последнего ответа."""
        rows = []
        for match, by_name in questions:
            if len(found) >= ENOUGH:
                break
            rows = self.sql(BY_NAME if by_name else AS_IS, (match, PER_QUERY))
            for (song,) in rows:
                found.setdefault(song)
        return len(rows)

    def ranked(self, words, songs, shift):
        rows = []
        for song in songs:
            name, lines = self.text(song)
            tier, whole = rank(words, name, lines)
            rows.append((shift + tier, whole, -self.priority.get(song, 0), sum(map(len, name)), song))
        return sorted(rows)

    def __call__(self, query):
        """[(ярус, песня)] — не больше SHOWN песен."""
        words = tokens(query, 8)
        if not words:
            return []
        rows = self.ranked(words, self.by_start(words, self.candidates(words)), 0)
        seen = {r[-1] for r in rows}

        def add(more):
            for r in more:
                if r[-1] not in seen:
                    seen.add(r[-1])
                    rows.append(r)

        def confident():
            return any(r[0] % 10 <= CONFIDENT for r in rows) or (len(words) == 1 and rows)

        stems = [stem(w) for w in words]
        if stems != words and len(rows) < SHOWN:  # DF5
            add(self.ranked(stems, self.candidates(stems), FORMS))
        if not confident() and len(words) >= 3:  # DF6: по очереди без одного слова, остальные рядом
            more = []
            for skip in range(len(words)):
                rest = stems[:skip] + stems[skip + 1:]
                near = ' NEAR/3 '.join(term(rest, i) for i in range(len(rest)))
                more += self.ranked(rest, [s for (s,) in self.sql(AS_IS, (near, PER_QUERY))], NEAR)
            add(sorted(more))
        if not confident():  # DF7: незнакомое слово заменить похожим из словаря индекса
            unknown = [i for i, w in enumerate(words) if not self.sql("SELECT 1 FROM songs_fts WHERE songs_fts MATCH ? LIMIT 1", (f'"{w}*"',))]
            # Незнакомых два — замена одного ничего не найдёт: второе есть в каждом из пяти запросов.
            if len(unknown) == 1 and len(words[unknown[0]]) >= 4:
                i = unknown[0]
                for other in self.similar(words[i]):
                    fixed = words[:i] + [other] + words[i + 1:]
                    add(self.ranked(fixed, self.candidates(fixed), NEAR))
        return [(r[0], r[-1]) for r in rows[:SHOWN]]

    def similar(self, word):
        """До трёх слов индекса на ту же букву с одной правкой (от восьми букв — с двумя); сначала ближе, потом частые."""
        edits = 1 if len(word) < 8 else 2
        found = []
        for other, songs in self.sql("SELECT term, documents FROM songs_fts_words WHERE col = '*' AND term BETWEEN ? AND ?", (word[0], word[0] + '\uffff')):
            if abs(len(other) - len(word)) <= edits:
                d = distance(word, other, edits)
                if d <= edits:
                    found.append((d, -songs, other))
        return [w for _, _, w in sorted(found)[:3]]


def distance(a, b, most):
    """Правки: замена, вставка, пропуск, перестановка соседних (OSA); больше most — неважно сколько."""
    before, row = None, list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        new = [i] + [0] * len(b)
        for j, y in enumerate(b, 1):
            new[j] = min(row[j] + 1, new[j - 1] + 1, row[j - 1] + (x != y))
            if i > 1 and j > 1 and x == b[j - 2] and a[i - 2] == y:
                new[j] = min(new[j], before[j - 2] + 1)
        if min(new) > most:
            return most + 1
        before, row = row, new
    return row[-1]


# ── Поиск, как он работает в 3.8.2-rc: SongDaoBase.findBySongText + limit = 10 строк «песня × сборник» ───────────────────
TODAY = """SELECT sn.song_id, matchinfo(songs_fts, 'x') AS matchinfo FROM books b JOIN book_statistic bs ON b.id = bs.id
  JOIN song_numbers sn ON sn.book_id = b.id JOIN songs_fts s ON s.docid = sn.song_id JOIN songs so ON so.id = sn.song_id
  WHERE bs.priority > 0 AND songs_fts MATCH ? ORDER BY matchinfo DESC LIMIT 10"""


def today(db, query):
    words = tokens(query, 8)
    return list(dict.fromkeys(r[0] for r in db.execute(TODAY, (' '.join(f'"{w}*"' for w in words),)))) if words else []


# ── измерение ────────────────────────────────────────────────────────────────────────────────────────────────────────────
SEED = int(sys.argv[sys.argv.index('--seed') + 1]) if '--seed' in sys.argv else 2026  # другие песни и вопросы
SETS = {'all': None, 'one': ['PV3300'], 'three': ['PV3300', 'PV2001', 'YunostIisusu']}


def fold_sql(column):
    for c in sorted(FOLD):
        column = "replace(%s, char(%d), %s)" % (column, ord(c), "char(%d)" % ord(FOLD[c]) if FOLD[c] else "''")
    return column


def open_copy(path, books):
    copy = os.path.join(tempfile.mkdtemp(prefix="pws-search-"), "songs.db")
    shutil.copy(path, copy)
    db = sqlite3.connect(copy)
    for (t,) in db.execute("SELECT name FROM sqlite_master WHERE type = 'trigger'").fetchall():
        db.execute("DROP TRIGGER " + t)
    db.execute("DROP TABLE IF EXISTS songs_fts")
    if books:
        marks = ','.join('?' * len(books))
        for t, c in (("song_numbers", "book_id"), ("book_statistic", "id")):
            db.execute(f"DELETE FROM {t} WHERE {c} NOT IN ({marks})", books)
        db.execute("DELETE FROM songs WHERE id NOT IN (SELECT song_id FROM song_numbers)")
    db.execute("CREATE VIEW songs_search_v AS SELECT id AS rowid, " + ", ".join(f"{fold_sql(c)} AS {c}" for c in COLUMNS) + " FROM songs")
    db.execute(f'CREATE VIRTUAL TABLE songs_fts USING fts4({", ".join(COLUMNS)}, tokenize=unicode61, content="songs_search_v")')
    db.execute("INSERT INTO songs_fts(songs_fts) VALUES('rebuild')")
    db.execute("CREATE VIRTUAL TABLE songs_fts_words USING fts4aux(songs_fts)")
    db.commit()
    return db, copy


def spoil(word):
    k, r = random.randrange(1, len(word) - 1), random.random()
    if r < .3:
        return word[:k] + word[k + 1:]
    if r < .6:
        return word[:k] + random.choice("абвгдежзийклмнопрстуфхцчшщья") + word[k + 1:]
    return word[:k] + word[k] + word[k:] if r < .8 else word[:k] + word[k + 1] + word[k] + word[k + 2:]


def other_form():
    try:
        import pymorphy3
    except ImportError:
        return None
    morph, odd = pymorphy3.MorphAnalyzer(), {'PRTF', 'PRTS', 'GRND', 'Supr', 'Cmp2', 'COMP', 'V-ey', 'V-oy', 'impr', 'Erro', 'Arch'}

    def change(word):
        for p in morph.parse(word):
            if p.is_known and p.tag.POS in ('NOUN', 'VERB', 'INFN', 'ADJF'):
                forms = sorted({f.word for f in p.lexeme if not odd & set(map(str, f.tag.grammemes))} - {word})
                return random.choice(forms) if forms else None
    return change


def questions(name, lyric, words_pool, change):
    """Что человек мог бы набрать, помня песню: (вид запроса, запрос)."""
    n = name.split()
    yield "название целиком", name
    if len(n) >= 3:
        yield "2 первых слова", " ".join(n[:2])
        yield "3 первых слова", " ".join(n[:3])
    lines = [l for l in lyric.splitlines() if not HEADING.match(l) and len(l.split()) >= 3]
    if len(lines) > 5:
        yield "3 слова из середины", " ".join(lines[len(lines) // 2].split()[:3])
    all_lines = lyric.splitlines()
    chorus = next((all_lines[i + 1].split() for i, l in enumerate(all_lines[:-1]) if re.match(r'\s*припев', l, re.I)), [])
    if len(chorus) >= 3:
        yield "3 слова припева", " ".join(chorus[:3])
    w = [t[0] for t in map(tokens, n) if len(t) == 1][:4]
    long = [k for k, x in enumerate(w) if len(x) >= 5]
    if len(w) == 4 and long:
        k = random.choice(long)
        yield "4 слова, в одном опечатка", " ".join(w[:k] + [spoil(w[k])] + w[k + 1:])
        yield "4 слова, одно перепутано", " ".join(w[:k] + [random.choice(words_pool)] + w[k + 1:])
        if long[0] < 2:
            yield "2 слова, в одном опечатка", " ".join(spoil(x) if i == long[0] else x for i, x in enumerate(w[:2]))
        form = change and change(w[k])
        if form:
            yield "4 слова, одно в другой форме", " ".join(w[:k] + [form] + w[k + 1:])


def sample_questions(db, songs, sample):
    """Одни и те же вопросы при каждом запуске: [(песня, название, [(вид, запрос)])]."""
    change = other_form()
    pool = [t for (t,) in db.execute("SELECT term FROM songs_fts_words WHERE col = '*' AND documents > 20") if len(t) >= 5]
    random.seed(SEED)
    return [(song, name, list(questions(name, lyric, pool, change))) for song, name, lyric in random.sample(songs, min(sample, len(songs)))]


def export(db, books, sample, path):
    songs = db.execute("SELECT id, name, lyric FROM songs").fetchall()
    with open(path, 'w', encoding='utf-8') as out:
        print("#books", *(books or [b for (b,) in db.execute("SELECT DISTINCT book_id FROM song_numbers ORDER BY 1")]), sep='\t', file=out)
        for song, name, asked in sample_questions(db, songs, sample):
            for kind, query in asked:
                print(kind, song, ' '.join(tokens(name)), ' '.join(query.split()), sep='\t', file=out)


def measure(db, sample):
    started = time.time()
    songs = db.execute("SELECT id, name, lyric FROM songs").fetchall()
    title = {i: ' '.join(tokens(n)) for i, n, _ in songs}
    search, table, spent, asked = Search(db), {}, [0.0, 0.0], 0
    for song, _, asked_about in sample_questions(db, songs, sample):
        for kind, query in asked_about:
            asked += 1
            t0 = time.perf_counter(); old = today(db, query)
            t1 = time.perf_counter(); new = [s for _, s in search(query)]
            t2 = time.perf_counter(); spent[0] += t1 - t0; spent[1] += t2 - t1
            for column, answer in enumerate((old, new)):
                # песня с тем же названием в другом издании — тоже ответ
                place = next((i for i, s in enumerate(answer) if s == song or title[s] == title[song]), None)
                row = table.setdefault(kind, [[0] * 5, [0] * 5])[column]
                row[0] += 1
                for i, ok in enumerate((place is None, place == 0, place is not None and place < 3, place is not None and place < 10), 1):
                    row[i] += ok
    print(f"песен {len(songs)}, выборка {min(sample, len(songs))}, запросов {asked}, {time.time() - started:.0f} с; "
          f"на запрос: сейчас {1000 * spent[0] / asked:.1f} мс, новый {1000 * spent[1] / asked:.1f} мс (Python, без шифрования), SQL-запросов {search.queries / asked:.1f}")
    print(f"{'что набрали':31}{'n':>4} | {'не найдена':^15} | {'первая':^15} | {'в первых 3':^15} | {'в первых 10':^15}\n{'':35} | " + " | ".join([f"{'сейчас':>7} {'новый':>7}"] * 4))
    for kind, (old, new) in table.items():
        print(f"{kind:31}{old[0]:4} | " + " | ".join(f"{100 * old[i] / old[0]:6.1f}% {100 * new[i] / new[0]:6.1f}%" for i in range(1, 5)))


if __name__ == '__main__':
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    scope = next((a for a in sys.argv[2:] if a in SETS), 'all')
    sample = next((int(a) for i, a in enumerate(sys.argv) if i > 1 and a.isdigit() and sys.argv[i - 1] != '--seed'), 150)
    db, copy = open_copy(sys.argv[1], SETS[scope])
    try:
        if '--ask' in sys.argv:
            query = sys.argv[sys.argv.index('--ask') + 1]
            names = dict(db.execute("SELECT id, name FROM songs"))
            print("сейчас:", *(f"   {names[s]}" for s in today(db, query)), sep="\n")
            print("новый (ярус, название):", *(f"   {t:2} {names[s]}" for t, s in Search(db)(query)[:15]), sep="\n")
        elif '--export' in sys.argv:
            export(db, SETS[scope], sample, sys.argv[sys.argv.index('--export') + 1])
        else:
            measure(db, sample)
    finally:
        db.close()
        shutil.rmtree(os.path.dirname(copy))
