#!/usr/bin/env python3
"""Наполняет lazy-ledger демо-данными через REST API и готовит CSV для проверки сценариев импорта.

Только стандартная библиотека Python 3.9+. Даты считаются от текущей даты (или --today).

  python3 seed_demo.py --base-url http://localhost:3000            # наполнить демо-пользователя
  python3 seed_demo.py --selfcheck                                  # прогнать всё на новом пользователе и сверить числа
"""
from __future__ import annotations

import argparse
import calendar
import json
import random
import sys
import urllib.error
import urllib.parse
import urllib.request
import uuid
from collections import Counter, defaultdict
from dataclasses import dataclass
from datetime import date, timedelta
from decimal import Decimal
from pathlib import Path

CARD = "Карта Дебетовая"
SAVINGS = "Накопительный счёт"
CREDIT = "Кредитная карта"
NO_CATEGORY = "Без категории"

CATEGORIES = {
    "Зарплата": "INCOME", "Подработка": "INCOME", "Проценты": "INCOME", "Кэшбэк": "INCOME",
    "Продукты": "EXPENSE", "Кафе и рестораны": "EXPENSE", "Транспорт": "EXPENSE", "Жильё": "EXPENSE",
    "Связь": "EXPENSE", "Здоровье": "EXPENSE", "Развлечения": "EXPENSE", "Подписки": "EXPENSE",
    "Одежда": "EXPENSE",
}

# (подстрока без учёта регистра, категория); порядок = приоритет. Описания операций строятся из этих слов.
RULES = [
    ("аванс", "Зарплата"), ("зарплата", "Зарплата"), ("подработка", "Подработка"),
    ("проценты", "Проценты"), ("кэшбэк", "Кэшбэк"),
    ("пятёрочка", "Продукты"), ("перекрёсток", "Продукты"), ("вкусвилл", "Продукты"),
    ("кофе", "Кафе и рестораны"), ("бургер", "Кафе и рестораны"), ("ресторан", "Кафе и рестораны"),
    ("метро", "Транспорт"), ("такси", "Транспорт"),
    ("аренда", "Жильё"), ("мтс", "Связь"), ("аптека", "Здоровье"),
    ("кинотеатр", "Развлечения"), ("steam", "Развлечения"),
    ("netflix", "Подписки"), ("яндекс плюс", "Подписки"), ("одежда", "Одежда"),
]

# множитель среднемесячных трат категории -> бюджет; < 1 даёт перерасход
BUDGET_FACTORS = {"Продукты": 1.10, "Кафе и рестораны": 0.90, "Транспорт": 1.20, "Развлечения": 0.60,
                  "Здоровье": 1.50, "Одежда": 1.00}
BUDGET_FIXED = {"Жильё": Decimal("46000"), "Связь": Decimal("700"), "Подписки": Decimal("1200")}

# Argon2id-хэш пароля demo-pass-123 (формат бэкенда); нужен для SQL-скрипта, где хэш посчитать нечем
DEMO_PASSWORD_HASH = ("$argon2id$v=19$m=19456,t=2,p=1$GROwx81eYgNfyv6IkGIJrQ$"
                      "95PKVxWnTiin54ZWJdp5iRu2AlBGn26pArFl5hVGIF0")
UUID_NAMESPACE = uuid.UUID("6f1c2f0e-8f5a-4d0e-9a53-1d6f4f0b7a11")

TRANSFER_SAVINGS = Decimal("30000.00")
TRANSFER_CREDIT = Decimal("20000.00")
# Суммы вне диапазона случайных операций, чтобы окно поиска содержало ровно эту пару.
LAG_INCOME = Decimal("26111.00")      # приход в выписке, списание с другого счёта накануне
LEAD_EXPENSE = Decimal("27222.00")    # расход в выписке, зачисление на другой счёт на следующий день
NEXT_DAY_ONLY = Decimal("28333.00")   # приход в выписке, списание той же суммы только на следующий день


# ---- модель данных --------------------------------------------------------------------------

@dataclass
class Op:
    account: str
    day: date
    amount: Decimal
    desc: str
    transfer: bool = False  # половина перевода между своими счетами
    pending: bool = False   # перевод, который связывает пользователь после загрузки выписки

    @property
    def key(self):
        return (self.account, self.day, self.amount, self.desc)


def categorize(desc: str, amount: Decimal) -> str | None:
    low = desc.lower()
    for pattern, category in RULES:
        if pattern in low and (CATEGORIES[category] == "INCOME") == (amount > 0):
            return category
    return None


def fmt(amount: Decimal) -> str:
    return f"{amount:.2f}"


def rub(amount: Decimal) -> str:
    return f"{int(abs(amount)):,}".replace(",", " ")


def csv_text(ops: list[Op]) -> str:
    rows = sorted(ops, key=lambda o: o.day)
    return "date;amount;description\n" + "".join(f"{o.day.isoformat()};{fmt(o.amount)};{o.desc}\n" for o in rows)


def month_start(today: date, back: int) -> date:
    index = today.year * 12 + today.month - 1 - back
    return date(index // 12, index % 12 + 1, 1)


def iter_months(start: date, today: date):
    d = start
    while d <= today:
        yield d
        d = month_start(d, -1)


def build_model(today: date, seed: int):
    """Возвращает (операции, окна выписок). Все даты не позже today."""
    rng = random.Random(seed)
    start = month_start(today, 3)
    cutoff_card = today - timedelta(days=6)    # основная выписка карты заканчивается здесь
    d_savings = today - timedelta(days=20)     # дата ожидающего перевода на накопительный
    d_credit = today - timedelta(days=14)      # дата ожидающего погашения кредитки
    overlap_from = today - timedelta(days=16)  # выписка-пересечение начинается здесь
    ops: list[Op] = []

    def money(lo: int, hi: int) -> Decimal:
        return Decimal(rng.randint(lo * 100, hi * 100)) / 100

    def add(account, day, amount, desc, **kw):
        if start <= day <= today:
            ops.append(Op(account, day, amount.quantize(Decimal("0.01")), desc, **kw))

    # фиксированные платежи и доходы по месяцам
    for first in iter_months(start, today):
        def on(n):
            return date(first.year, first.month, min(n, calendar.monthrange(first.year, first.month)[1]))
        add(CARD, on(1), Decimal("-45000"), "Аренда квартиры")
        add(CARD, on(3), Decimal("-650"), "МТС оплата связи")
        add(CARD, on(7), Decimal("-899"), "Netflix подписка")
        add(CARD, on(12), Decimal("-299"), "Яндекс Плюс подписка")
        add(CARD, on(10), Decimal("50000"), "Аванс ООО Ромашка")
        add(CARD, on(25), Decimal("100000"), "Зарплата ООО Ромашка")
        add(CARD, on(rng.randint(14, 22)), money(8000, 25000), "Подработка: оплата заказа")
        month_end = date(first.year, first.month, calendar.monthrange(first.year, first.month)[1])
        add(SAVINGS, month_end, money(400, 900), "Проценты по вкладу")

    # повседневные траты
    day = start
    while day <= today:
        if rng.random() < 0.55:
            shop = rng.choice(["Пятёрочка", "Перекрёсток", "ВкусВилл"])
            add(CARD, day, -money(300, 4500), f"{shop} покупка продуктов")
        if rng.random() < 0.40:
            place = rng.choice(["Кофейня Surf Coffee", "Бургер Кинг", "Ресторан Пастарелла"])
            add(CARD, day, -money(180, 1800 if "Ресторан" in place else 450), place)
        if rng.random() < 0.35:
            if rng.random() < 0.6:
                add(CARD, day, Decimal("-62"), "Метро поездка")
            else:
                add(CARD, day, -money(300, 900), "Яндекс Go такси")
        if rng.random() < 0.05:
            add(CARD, day, -money(400, 3500), "Аптека Горздрав")
        if rng.random() < 0.05:
            add(CARD, day, -money(400, 1500), rng.choice(["Кинотеатр Формула Кино", "Steam пополнение"]))
        if rng.random() < 0.04:
            add(CARD, day, -money(3000, 9000), "Одежда: Zara")
        if rng.random() < 0.05:
            add(CARD, day, -money(500, 3000), "ИП Петров И.И.")  # без категории: ручная разметка
        if rng.random() < 0.22:
            add(CREDIT, day, -money(300, 6000), rng.choice(
                ["Ресторан Белуга", "Одежда: Lamoda", "Кинотеатр Октябрь", "Бургер Кинг", "ИП Сидоров А.А."]))
        day += timedelta(days=1)

    # сценарий 1: две одинаковые покупки в один день внутри окна пересечения и в «новой» части
    add(CARD, today - timedelta(days=12), Decimal("-250"), "Кофейня Surf Coffee")
    add(CARD, today - timedelta(days=12), Decimal("-250"), "Кофейня Surf Coffee")
    add(CARD, today - timedelta(days=3), Decimal("-62"), "Метро поездка")
    add(CARD, today - timedelta(days=3), Decimal("-62"), "Метро поездка")

    # переводы между своими счетами; ожидающие пары живут в разных выписках
    for n in range(4):
        d = d_savings - timedelta(days=30 * n)
        pending = n == 0
        add(CARD, d, -TRANSFER_SAVINGS, "Перевод на накопительный счёт", transfer=True, pending=pending)
        add(SAVINGS, d, TRANSFER_SAVINGS, "Пополнение с карты", transfer=True, pending=pending)
        d = d_credit - timedelta(days=30 * n)
        add(CARD, d, -TRANSFER_CREDIT, "Погашение кредитной карты", transfer=True, pending=pending)
        add(CREDIT, d, TRANSFER_CREDIT, "Погашение задолженности", transfer=True, pending=pending)
    add(SAVINGS, d_savings + timedelta(days=1), Decimal("120.50"), "Кэшбэк на остаток")

    # Окно поиска: приход в выписке, списание с карты уже загружено накануне.
    add(CARD, d_savings + timedelta(days=1), -LAG_INCOME, "Перевод на накопительный накануне",
        transfer=True, pending=True)
    add(SAVINGS, d_savings + timedelta(days=2), LAG_INCOME, "Зачисление с карты на следующий день",
        transfer=True, pending=True)
    # Окно поиска: расход в выписке, зачисление на карту уже загружено на следующий день.
    add(CREDIT, d_credit, -LEAD_EXPENSE, "Перевод на дебетовую карту", transfer=True, pending=True)
    add(CARD, d_credit + timedelta(days=1), LEAD_EXPENSE, "Зачисление с кредитной карты", transfer=True, pending=True)
    # Приход в выписке, а списание той же суммы есть только на следующий день: парой не является.
    add(SAVINGS, d_savings, NEXT_DAY_ONLY, "Поступление, списание только на следующий день")
    add(CARD, d_savings + timedelta(days=1), -NEXT_DAY_ONLY, "Списание на следующий день после поступления")

    windows = {"cutoff_card": cutoff_card, "d_savings": d_savings, "d_credit": d_credit,
               "overlap_from": overlap_from, "start": start, "today": today}
    return ops, windows


def split(ops, w):
    loaded = [o for o in ops if (o.account == CARD and o.day <= w["cutoff_card"])
              or (o.account == SAVINGS and o.day < w["d_savings"])
              or (o.account == CREDIT and o.day < w["d_credit"])]
    files = {
        "01-overlap-card.csv": (CARD, [o for o in ops if o.account == CARD and w["overlap_from"] <= o.day]),
        "02-transfer-savings.csv": (SAVINGS, [o for o in ops if o.account == SAVINGS and o.day >= w["d_savings"]]),
        "03-transfer-credit.csv": (CREDIT, [o for o in ops if o.account == CREDIT and o.day >= w["d_credit"]]),
    }
    return loaded, files


def expected_import(db_ops: list[Op], file_ops: list[Op]) -> dict:
    """Дедупликация по количеству (IMP-004) и «не найдено в файле» (unmatchedExisting)."""
    db, fl = Counter(o.key for o in db_ops), Counter(o.key for o in file_ops)
    lo, hi = min(o.day for o in file_ops), max(o.day for o in file_ops)
    imported = sum(max(0, n - db[k]) for k, n in fl.items())
    unmatched = sum(max(0, n - fl[k]) for k, n in db.items() if lo <= k[1] <= hi)
    return {"totalRows": len(file_ops), "imported": imported, "skippedDuplicates": len(file_ops) - imported,
            "unmatchedExisting": unmatched, "periodFrom": lo.isoformat(), "periodTo": hi.isoformat()}


def merge(db: list[Op], rows: list[Op]) -> list[Op]:
    """База после импорта: по каждому ключу остаётся max(в базе, в файле) операций."""
    have, seen, result = Counter(o.key for o in db), Counter(), list(db)
    for o in rows:
        seen[o.key] += 1
        if seen[o.key] > have[o.key]:
            result.append(o)
    return result


def is_transfer_pair(a: Op, b: Op) -> bool:
    """Приход в тот же день, что расход, или на следующий календарный день. Счета разные."""
    if a.account == b.account or a.amount != -b.amount:
        return False
    expense, income = (a, b) if a.amount < 0 else (b, a)
    return income.day == expense.day or income.day == expense.day + timedelta(days=1)


def check_no_accidental_pairs(ops: list[Op]):
    """Кроме задуманных переводов, ни одна пара (дата, модуль суммы) не должна выглядеть как перевод.
    У перевода ровно одна пара в окне поиска, иначе предложение не появится или появится лишнее."""
    groups = defaultdict(list)
    for o in ops:
        groups[(o.day, abs(o.amount))].append(o)
    for (day, amount), group in groups.items():
        neg = [o for o in group if o.amount < 0]
        pos = [o for o in group if o.amount > 0]
        same_day_pair = len(neg) == 1 and len(pos) == 1 and neg[0].account != pos[0].account
        if same_day_pair and not (neg[0].transfer and pos[0].transfer):
            raise SystemExit(f"Случайная пара на {day}: {amount}. Запустите с другим --seed.")
        if any(o.transfer for o in group) and not all(o.transfer for o in group):
            raise SystemExit(f"Перевод на {day} смешан с обычной операцией {amount}. Запустите с другим --seed.")
        if same_day_pair and len(group) != 2:
            raise SystemExit(f"Перевод на {day} неоднозначен ({len(group)} операций). Запустите с другим --seed.")

    for o in ops:
        if not o.transfer:
            continue
        mates = [other for other in ops if other is not o and other.transfer and is_transfer_pair(o, other)]
        if len(mates) != 1:
            raise SystemExit(f"У перевода {o.account} {o.day} {o.amount} пар: {len(mates)}.")
        days = {o.day, o.day + timedelta(days=1)} if o.amount < 0 else {o.day, o.day - timedelta(days=1)}
        window = [x for x in ops if abs(x.amount) == abs(o.amount) and x.day in days]
        if len(window) != 2:
            raise SystemExit(f"Окно перевода {o.day} {o.amount} содержит {len(window)} операций, ожидались 2.")


def expected_report(ops: list[Op], first: date) -> dict:
    last = date(first.year, first.month, calendar.monthrange(first.year, first.month)[1])
    month_ops = [o for o in ops if first <= o.day <= last and not o.transfer]
    by_category = defaultdict(Decimal)
    for o in month_ops:
        if o.amount < 0:
            by_category[categorize(o.desc, o.amount) or NO_CATEGORY] += -o.amount
    return {
        "income": sum((o.amount for o in month_ops if o.amount > 0), Decimal(0)),
        "expense": sum((-o.amount for o in month_ops if o.amount < 0), Decimal(0)),
        "uncategorized": sum(1 for o in month_ops if categorize(o.desc, o.amount) is None),
        "byCategory": dict(by_category),
    }


# ---- HTTP -----------------------------------------------------------------------------------

class ApiError(Exception):
    def __init__(self, status, body):
        super().__init__(f"HTTP {status}: {body}")
        self.status, self.body = status, body


class Api:
    def __init__(self, base_url: str):
        self.base = base_url.rstrip("/") + "/api"
        self.token = None

    def _send(self, req):
        if self.token:
            req.add_header("Authorization", f"Bearer {self.token}")
        try:
            with urllib.request.urlopen(req, timeout=60) as resp:
                raw = resp.read().decode("utf-8")
                return json.loads(raw) if raw else None
        except urllib.error.HTTPError as e:
            raise ApiError(e.code, e.read().decode("utf-8", "replace")) from None
        except urllib.error.URLError as e:
            raise SystemExit(f"Нет связи с {self.base}: {e.reason}. Запущен ли стек (docker compose up)?") from None

    def call(self, method, path, body=None):
        data = json.dumps(body).encode("utf-8") if body is not None else None
        req = urllib.request.Request(self.base + path, data=data, method=method)
        if data is not None:
            req.add_header("Content-Type", "application/json")
        return self._send(req)

    def upload(self, account_id: str, filename: str, content: str):
        boundary = uuid.uuid4().hex
        parts = [
            f"--{boundary}\r\nContent-Disposition: form-data; name=\"accountId\"\r\n\r\n{account_id}\r\n",
            f"--{boundary}\r\nContent-Disposition: form-data; name=\"file\"; filename=\"{filename}\"\r\n"
            f"Content-Type: text/csv\r\n\r\n{content}\r\n--{boundary}--\r\n",
        ]
        req = urllib.request.Request(self.base + "/imports", data="".join(parts).encode("utf-8"), method="POST")
        req.add_header("Content-Type", f"multipart/form-data; boundary={boundary}")
        return self._send(req)

    def sign_in(self, email: str, password: str):
        try:
            self.call("POST", "/auth/register", {"email": email, "password": password})
        except ApiError as e:
            if e.status != 409:
                raise
        self.token = self.call("POST", "/auth/login", {"email": email, "password": password})["accessToken"]


# ---- наполнение -----------------------------------------------------------------------------

def find_tx(api: Api, account_id: str, op: Op) -> str:
    page = api.call("GET", f"/transactions?accountId={account_id}&from={op.day}&to={op.day}&size=200")
    for item in page["content"]:
        if item["amount"] == fmt(op.amount) and item["description"] == op.desc:
            return item["id"]
    raise SystemExit(f"Операция не найдена после импорта: {op}")


def linked_pairs(ops: list[Op]) -> list[tuple[Op, Op]]:
    """Подтверждённые переводы: (списание, зачисление). Ожидающие пары не включаются."""
    result = []
    for out in (o for o in ops if o.transfer and o.amount < 0 and not o.pending):
        partner = SAVINGS if out.desc.startswith("Перевод на накопительный") else CREDIT
        incoming = next(o for o in ops if o.transfer and o.amount > 0 and o.account == partner
                        and o.day == out.day and o.amount == -out.amount)
        result.append((out, incoming))
    return result


def compute_budgets(ops: list[Op], w: dict) -> list[tuple[date, str, Decimal]]:
    """Бюджеты (месяц, категория, сумма): среднее по полным месяцам, умноженное на коэффициент категории."""
    spent = defaultdict(lambda: defaultdict(Decimal))
    for o in ops:
        category = categorize(o.desc, o.amount)
        if not o.transfer and o.amount < 0 and category:
            spent[category][o.day.replace(day=1)] += -o.amount
    months = list(iter_months(w["start"], w["today"]))
    result = []
    for category, factor in BUDGET_FACTORS.items():
        values = [spent[category][m] for m in months[:-1]] or [Decimal(0)]
        mean = sum(values, Decimal(0)) / len(values)
        amount = max(Decimal(100), (mean * Decimal(str(factor)) / 100).to_integral_value(rounding="ROUND_CEILING") * 100)
        result += [(m, category, amount) for m in months]
    for category, amount in BUDGET_FIXED.items():
        result += [(m, category, amount) for m in months]
    return result


def seed(api: Api, ops: list[Op], loaded: list[Op], w: dict) -> dict:
    if api.call("GET", "/accounts"):
        raise SystemExit("У пользователя уже есть данные. Используйте другой --email, --unique-user или "
                         "очистите базу: docker compose down -v")
    accounts = {name: api.call("POST", "/accounts", {"name": name})["id"] for name in (CARD, SAVINGS, CREDIT)}
    categories = {n: api.call("POST", "/categories", {"name": n, "type": t})["id"] for n, t in CATEGORIES.items()}
    for pattern, category in RULES:  # правила создаются до импорта, чтобы он их применил
        api.call("POST", "/rules", {"pattern": pattern, "categoryId": categories[category]})

    for name, account_id in accounts.items():
        statement = [o for o in loaded if o.account == name]
        report = api.upload(account_id, f"seed-{name}.csv", csv_text(statement))
        print(f"  выписка «{name}»: добавлено {report['imported']}, по правилам {report['categorizedByRules']}")

    pairs = linked_pairs(ops)
    for out, incoming in pairs:
        api.call("POST", "/transfers", {
            "outgoingTransactionId": find_tx(api, accounts[CARD], out),
            "incomingTransactionId": find_tx(api, accounts[incoming.account], incoming)})
    print(f"  подтверждено переводов: {len(pairs)}")

    budgets = compute_budgets(ops, w)
    for month, category, amount in budgets:
        api.call("PUT", f"/budgets/{month:%Y-%m}/{categories[category]}", {"amount": fmt(amount)})
    print(f"  бюджетов: {len(budgets)}")
    return accounts


# ---- SQL-скрипт ------------------------------------------------------------------------------

def q(text: str) -> str:
    return "'" + text.replace("'", "''") + "'"


def build_sql(ops: list[Op], loaded: list[Op], w: dict, email: str, password_hash: str) -> str:
    """Прямое наполнение Postgres: то же состояние, что даёт скрипт через API (выписки загружены, переводы
    подтверждены), кроме ожидающих половин переводов. Идентификаторы детерминированы."""
    def uid(*parts) -> str:
        return str(uuid.uuid5(UUID_NAMESPACE, "|".join(str(p) for p in parts)))

    user = uid("user", email)
    accounts = {n: uid("account", n) for n in (CARD, SAVINGS, CREDIT)}
    categories = {n: uid("category", n) for n in CATEGORIES}
    imports = {n: uid("import", n) for n in accounts}

    tx_ids: dict[tuple, str] = {}
    seen = Counter()

    def tx_id(op: Op) -> str:
        if id(op) not in tx_ids:
            seen[op.key] += 1
            tx_ids[id(op)] = uid("tx", *op.key, seen[op.key])
        return tx_ids[id(op)]

    lines = [
        "-- Демо-данные lazy-ledger: пользователь, счета, категории, правила, операции, переводы, бюджеты.",
        f"-- Снимок на {w['today'].isoformat()} (период {w['start'].isoformat()} – {w['today'].isoformat()}).",
        f"-- Вход: {email} / demo-pass-123. Сформирован scripts/seed_demo.py, вручную не редактируйте.",
        "-- Запуск: сервис seed в docker compose (после миграций Flyway).",
        "-- Вручную: docker compose exec -T db psql -U lazyledger -d lazyledger < demo-data/seed.sql",
        "\\set ON_ERROR_STOP on",
        "BEGIN;",
        "DO $$ BEGIN",
        f"  IF EXISTS (SELECT 1 FROM users WHERE email = {q(email)}) THEN",
        f"    RAISE EXCEPTION 'Пользователь {email} уже существует. Очистите базу: docker compose down -v';",
        "  END IF;",
        "END $$;",
        "",
        f"INSERT INTO users (id, email, password_hash) VALUES ({q(user)}, {q(email)}, {q(password_hash)});",
        "",
        "INSERT INTO accounts (id, name, kind) VALUES",
        ",\n".join(f"  ({q(i)}, {q(n)}, 'PERSONAL')" for n, i in accounts.items()) + ";",
        "",
        "INSERT INTO account_members (account_id, user_id) VALUES",
        ",\n".join(f"  ({q(i)}, {q(user)})" for i in accounts.values()) + ";",
        "",
        "INSERT INTO categories (id, user_id, name, type) VALUES",
        ",\n".join(f"  ({q(categories[n])}, {q(user)}, {q(n)}, {q(t)})" for n, t in CATEGORIES.items()) + ";",
        "",
        "INSERT INTO category_rules (id, user_id, pattern, category_id, position) VALUES",
        ",\n".join(f"  ({q(uid('rule', i))}, {q(user)}, {q(p)}, {q(categories[c])}, {i})"
                   for i, (p, c) in enumerate(RULES, 1)) + ";",
        "",
        "-- Записи об импорте: операции ниже считаются загруженными тремя выписками",
        "INSERT INTO imports (id, created_by_user_id, account_id, file_name, period_from, period_to, total_rows, imported,",
        "                     skipped_duplicates, categorized_by_rules, unmatched_existing) VALUES",
    ]
    rows = []
    for name in accounts:
        mine = [o for o in loaded if o.account == name]
        rows.append(f"  ({q(imports[name])}, {q(user)}, {q(accounts[name])}, {q('seed-' + name + '.csv')}, "
                    f"{q(min(o.day for o in mine).isoformat())}, {q(max(o.day for o in mine).isoformat())}, "
                    f"{len(mine)}, {len(mine)}, 0, {sum(1 for o in mine if categorize(o.desc, o.amount))}, 0)")
    lines += [",\n".join(rows) + ";", "",
              "INSERT INTO transactions (id, account_id, import_id, booked_on, amount, description, category_id) VALUES"]
    tx_rows = []
    for o in sorted(loaded, key=lambda o: (o.day, o.account)):
        category = None if o.transfer else categorize(o.desc, o.amount)
        tx_rows.append(f"  ({q(tx_id(o))}, {q(accounts[o.account])}, {q(imports[o.account])}, "
                       f"{q(o.day.isoformat())}, {fmt(o.amount)}, {q(o.desc)}, "
                       f"{q(categories[category]) if category else 'NULL'})")
    lines += [",\n".join(tx_rows) + ";", ""]

    pairs = linked_pairs(ops)
    lines += ["INSERT INTO transfers (id, user_id, outgoing_transaction_id, incoming_transaction_id) VALUES",
              ",\n".join(f"  ({q(uid('transfer', tx_id(a)))}, {q(user)}, {q(tx_id(a))}, {q(tx_id(b))})"
                         for a, b in pairs) + ";", ""]
    lines += ["INSERT INTO budgets (id, user_id, category_id, month, amount) VALUES",
              ",\n".join(f"  ({q(uid('budget', m, c))}, {q(user)}, {q(categories[c])}, {q(m.isoformat())}, {fmt(a)})"
                         for m, c, a in compute_budgets(ops, w)) + ";",
              "", "COMMIT;", ""]
    return "\n".join(lines)


# ---- описание сценариев и самопроверка ------------------------------------------------------

def scenario_readme(files, loaded, ops, w) -> str:
    lines = ["# Демо-выписки для проверки импорта", "",
             f"Сформировано для даты {w['today'].isoformat()}. Загружайте на странице «Импорт» по порядку.", ""]
    exp1 = expected_import([o for o in loaded if o.account == CARD], files["01-overlap-card.csv"][1])
    two_old = (w["today"] - timedelta(days=12)).isoformat()
    two_new = (w["today"] - timedelta(days=3)).isoformat()
    lines += [
        "## 01-overlap-card.csv: выписка пересекается с уже загруженной", "",
        f"Счёт: **{CARD}**. Файл покрывает {exp1['periodFrom']} – {exp1['periodTo']}; "
        f"из {exp1['totalRows']} строк {exp1['skippedDuplicates']} уже есть в базе.", "",
        f"- Ожидаемый отчёт: строк {exp1['totalRows']}, добавлено **{exp1['imported']}**, "
        f"пропущено как дубли **{exp1['skippedDuplicates']}**, не найдено в файле {exp1['unmatchedExisting']}.",
        f"- {two_old}: «Кофейня Surf Coffee» −250.00 куплена дважды, уже была в базе дважды. После импорта "
        "по-прежнему **две** операции (не четыре и не одна).",
        f"- {two_new}: «Метро поездка» −62.00 дважды в новой части файла. После импорта **две** новые операции.",
        "- Повторная загрузка того же файла ничего не добавляет.",
    ]
    lag_out = next(o for o in ops if o.amount == -LAG_INCOME)
    lag_in = next(o for o in ops if o.amount == LAG_INCOME)
    lead_out = next(o for o in ops if o.amount == -LEAD_EXPENSE)
    lead_in = next(o for o in ops if o.amount == LEAD_EXPENSE)
    late_in = next(o for o in ops if o.amount == NEXT_DAY_ONLY)
    late_out = next(o for o in ops if o.amount == -NEXT_DAY_ONLY)
    lines += [
        f"- {lead_in.day.isoformat()}: зачисление {rub(LEAD_EXPENSE)} ₽ с кредитной карты уже есть в базе "
        "(пара к расходу из выписки кредитки) и пропускается как дубль.", "",
    ]

    account, rows = files["02-transfer-savings.csv"]
    exp = expected_import([o for o in loaded if o.account == account], rows)
    same = next(o for o in rows if o.amount == TRANSFER_SAVINGS)
    lines += [
        "## 02-transfer-savings.csv: приход ищут на день раньше", "",
        f"Счёт: **{SAVINGS}**.", "",
        f"- Ожидаемый отчёт: строк {exp['totalRows']}, добавлено **{exp['imported']}**, дублей 0.",
        f"- **{rub(TRANSFER_SAVINGS)} ₽**, {same.day.isoformat()}. Списание «Перевод на накопительный счёт» "
        f"уже есть на «{CARD}» в тот же день; зачисление приходит в этом файле. Пара предлагается.",
        f"- **{rub(LAG_INCOME)} ₽**. Зачисление {lag_in.day.isoformat()} («{lag_in.desc}»): списание "
        f"с «{CARD}» уже есть накануне, {lag_out.day.isoformat()} («{lag_out.desc}»). "
        "Приход ищут на день раньше — пара предлагается.",
        f"- **{rub(NEXT_DAY_ONLY)} ₽**. Зачисление {late_in.day.isoformat()} («{late_in.desc}»): списание "
        f"той же суммы с «{CARD}» есть только на следующий день, {late_out.day.isoformat()} "
        f"(«{late_out.desc}»). Приход накануне расхода парой не является, перевод **не предлагается**.",
        f"- После импорта блок «Поиск переводов» найдёт **2** возможных перевода "
        f"({rub(TRANSFER_SAVINGS)} ₽ и {rub(LAG_INCOME)} ₽). {rub(NEXT_DAY_ONLY)} ₽ в списке не будет.",
        "- «Подтвердить» уменьшает доход месяца зачисления и расход месяца списания на сумму перевода.", "",
    ]

    account, rows = files["03-transfer-credit.csv"]
    exp = expected_import([o for o in loaded if o.account == account], rows)
    same = next(o for o in rows if o.amount == TRANSFER_CREDIT)
    lines += [
        "## 03-transfer-credit.csv: расход ищут на день позже", "",
        f"Счёт: **{CREDIT}**.", "",
        f"- Ожидаемый отчёт: строк {exp['totalRows']}, добавлено **{exp['imported']}**, дублей 0.",
        f"- **{rub(TRANSFER_CREDIT)} ₽**, {same.day.isoformat()}. Списание «Погашение кредитной карты» "
        f"уже есть на «{CARD}» в тот же день; зачисление приходит в этом файле. Пара предлагается.",
        f"- **{rub(LEAD_EXPENSE)} ₽**. Расход {lead_out.day.isoformat()} («{lead_out.desc}»): зачисление "
        f"на «{CARD}» уже есть на следующий день, {lead_in.day.isoformat()} («{lead_in.desc}»). "
        "Расход ищут на день позже — пара предлагается.",
        f"- После импорта блок «Поиск переводов» найдёт **2** возможных перевода "
        f"({rub(TRANSFER_CREDIT)} ₽ и {rub(LEAD_EXPENSE)} ₽).",
        "- «Подтвердить» уменьшает доход месяца зачисления и расход месяца списания на сумму перевода.", "",
    ]
    return "\n".join(lines)


def assert_eq(label, actual, expected):
    if actual != expected:
        raise SystemExit(f"НЕ СОВПАЛО: {label}: получено {actual!r}, ожидалось {expected!r}")
    print(f"  ok  {label}: {actual}")


def selfcheck(api: Api, ops, loaded, files, accounts, w):
    print("Самопроверка сценариев:")
    assert_eq("предложений переводов до загрузки", len(api.call("GET", "/transfers/suggestions")), 0)

    db = list(loaded)
    for name, (account, rows) in files.items():
        expected = expected_import([o for o in db if o.account == account], rows)
        report = api.upload(accounts[account], name, csv_text(rows))
        for field in ("totalRows", "imported", "skippedDuplicates", "unmatchedExisting", "periodFrom", "periodTo"):
            assert_eq(f"{name}: {field}", report[field], expected[field])
        db = merge(db, rows)

        found = api.call("GET", f"/transfers/suggestions?importId={report['id']}")
        if name.startswith("01"):
            assert_eq(f"{name}: найдено переводов", len(found), 0)
            twice = api.call("GET", f"/transactions?accountId={accounts[CARD]}&from={w['today'] - timedelta(days=12)}"
                                    f"&to={w['today'] - timedelta(days=12)}&q=Surf&size=200")["content"]
            assert_eq("две одинаковые покупки остались двумя (старые)",
                      sum(1 for t in twice if t["amount"] == "-250.00"), 2)
            new_day = w["today"] - timedelta(days=3)
            metro = api.call("GET", f"/transactions?accountId={accounts[CARD]}&from={new_day}&to={new_day}"
                                    f"&q={urllib.parse.quote('Метро')}&size=200")["content"]
            expected_metro = sum(1 for o in ops if o.account == CARD and o.day == new_day and o.desc == "Метро поездка")
            assert_eq("две одинаковые покупки остались двумя (новые)",
                      sum(1 for t in metro if t["amount"] == "-62.00"), expected_metro)
            again = api.upload(accounts[CARD], name, csv_text(rows))
            assert_eq(f"{name}: повторная загрузка добавила", again["imported"], 0)
        else:
            pending = sorted(abs(o.amount) for o in rows if o.transfer and o.pending)
            got = sorted(abs(Decimal(s["outgoing"]["amount"])) for s in found)
            assert_eq(f"{name}: суммы найденных переводов", got, pending)
            assert_eq(f"{name}: списание только на следующий день не предложено",
                      sum(1 for s in found if abs(Decimal(s["outgoing"]["amount"])) == NEXT_DAY_ONLY), 0)
            for suggestion in found:
                outgoing, incoming = suggestion["outgoing"], suggestion["incoming"]
                out_month, in_month = outgoing["bookedOn"][:7], incoming["bookedOn"][:7]
                before_out = api.call("GET", f"/reports/monthly?month={out_month}")
                before_in = before_out if in_month == out_month else api.call("GET", f"/reports/monthly?month={in_month}")
                api.call("POST", "/transfers", {"outgoingTransactionId": outgoing["id"],
                                                "incomingTransactionId": incoming["id"]})
                after_out = api.call("GET", f"/reports/monthly?month={out_month}")
                after_in = after_out if in_month == out_month else api.call("GET", f"/reports/monthly?month={in_month}")
                amount = abs(Decimal(outgoing["amount"]))
                assert_eq(f"{name}: расход {out_month} уменьшился на {amount}",
                          Decimal(before_out["expense"]) - Decimal(after_out["expense"]), amount)
                assert_eq(f"{name}: доход {in_month} уменьшился на {amount}",
                          Decimal(before_in["income"]) - Decimal(after_in["income"]), amount)

    for first in iter_months(w["start"], w["today"]):
        want = expected_report(ops, first)
        got = api.call("GET", f"/reports/monthly?month={first:%Y-%m}")
        assert_eq(f"отчёт {first:%Y-%m}: доходы", Decimal(got["income"]), want["income"])
        assert_eq(f"отчёт {first:%Y-%m}: расходы", Decimal(got["expense"]), want["expense"])
        assert_eq(f"отчёт {first:%Y-%m}: без категории", got["uncategorizedCount"], want["uncategorized"])
        by_category = {i["categoryName"]: Decimal(i["amount"]) for i in got["expenseByCategory"] if Decimal(i["amount"])}
        assert_eq(f"отчёт {first:%Y-%m}: расходы по категориям", by_category, want["byCategory"])
    assert_eq("предложений переводов в конце", len(api.call("GET", "/transfers/suggestions")), 0)
    print("Самопроверка пройдена.")


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--base-url", default="http://localhost:3000", help="адрес фронтенда (nginx) или бэкенда")
    p.add_argument("--email", default="demo@example.com")
    p.add_argument("--password", default="demo-pass-123")
    p.add_argument("--unique-user", action="store_true", help="завести нового пользователя со случайным email")
    p.add_argument("--out", default="demo-data/generated", help="каталог для CSV-выписок и README")
    p.add_argument("--sql", metavar="PATH", help="записать SQL-скрипт наполнения базы")
    p.add_argument("--password-hash", default=DEMO_PASSWORD_HASH, help="Argon2id-хэш для SQL-скрипта")
    p.add_argument("--offline", action="store_true", help="только записать файлы, без обращения к API")
    p.add_argument("--check-existing", action="store_true",
                   help="не наполнять: пройти сценарии для уже загруженного данными SQL пользователя --email")
    p.add_argument("--seed", type=int, default=42)
    p.add_argument("--today", type=date.fromisoformat, default=date.today(), help="для воспроизводимости")
    p.add_argument("--selfcheck", action="store_true", help="пройти сценарии на новом пользователе и сверить числа")
    args = p.parse_args()

    today = args.today
    ops, w = build_model(today, args.seed)
    check_no_accidental_pairs(ops)
    loaded, files = split(ops, w)

    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    for name, (_, rows) in files.items():
        (out / name).write_text(csv_text(rows), encoding="utf-8")
    (out / "README.md").write_text(scenario_readme(files, loaded, ops, w), encoding="utf-8")

    if args.sql:
        sql_path = Path(args.sql)
        sql_path.parent.mkdir(parents=True, exist_ok=True)
        sql_path.write_text(build_sql(ops, loaded, w, args.email, args.password_hash), encoding="utf-8")
        print(f"SQL-скрипт: {sql_path.resolve()}")
    if not args.offline:
        api = Api(args.base_url)
        email = f"demo-{uuid.uuid4().hex[:8]}@example.com" if args.unique_user or args.selfcheck else args.email
        api.sign_in(email, args.password)
        print(f"Пользователь {email} (пароль {args.password}); период {w['start']} – {today}")
        if args.check_existing:
            accounts = {a["name"]: a["id"] for a in api.call("GET", "/accounts")}
            selfcheck(api, ops, loaded, files, accounts, w)
        else:
            accounts = seed(api, ops, loaded, w)
            if args.selfcheck:
                selfcheck(api, ops, loaded, files, accounts, w)
    print(f"\nВыписки для загрузки: {out.resolve()}\n  " + "\n  ".join(files) + "\n  README.md (ожидаемые результаты)")


if __name__ == "__main__":
    try:
        main()
    except ApiError as e:
        sys.exit(f"Ошибка API: {e}")
