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

TRANSFER_SAVINGS = Decimal("30000.00")
TRANSFER_CREDIT = Decimal("20000.00")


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


def check_no_accidental_pairs(ops: list[Op]):
    """Кроме задуманных переводов, ни одна пара (дата, модуль суммы) не должна выглядеть как перевод."""
    groups = defaultdict(list)
    for o in ops:
        groups[(o.day, abs(o.amount))].append(o)
    for (day, amount), group in groups.items():
        neg = [o for o in group if o.amount < 0]
        pos = [o for o in group if o.amount > 0]
        looks_like_pair = len(neg) == 1 and len(pos) == 1 and neg[0].account != pos[0].account
        if looks_like_pair and not (neg[0].transfer and pos[0].transfer):
            raise SystemExit(f"Случайная пара на {day}: {amount}. Запустите с другим --seed.")
        if any(o.transfer for o in group) and len(group) != 2:
            raise SystemExit(f"Перевод на {day} неоднозначен ({len(group)} операций). Запустите с другим --seed.")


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

    linked = 0
    for out in (o for o in ops if o.transfer and o.amount < 0 and not o.pending):
        partner_account = SAVINGS if out.desc.startswith("Перевод на накопительный") else CREDIT
        incoming = next(o for o in ops if o.transfer and o.amount > 0 and o.account == partner_account
                        and o.day == out.day and o.amount == -out.amount)
        api.call("POST", "/transfers", {
            "outgoingTransactionId": find_tx(api, accounts[CARD], out),
            "incomingTransactionId": find_tx(api, accounts[partner_account], incoming)})
        linked += 1
    print(f"  подтверждено переводов: {linked}")

    spent = defaultdict(lambda: defaultdict(Decimal))
    for o in ops:
        category = categorize(o.desc, o.amount)
        if not o.transfer and o.amount < 0 and category:
            spent[category][o.day.replace(day=1)] += -o.amount
    months = list(iter_months(w["start"], w["today"]))
    budgets = 0
    for category, factor in BUDGET_FACTORS.items():
        values = [spent[category][m] for m in months[:-1]] or [Decimal(0)]  # среднее по полным месяцам
        mean = sum(values, Decimal(0)) / len(values)
        amount = max(Decimal(100), (mean * Decimal(str(factor)) / 100).to_integral_value(rounding="ROUND_CEILING") * 100)
        for m in months:
            api.call("PUT", f"/budgets/{m:%Y-%m}/{categories[category]}", {"amount": fmt(amount)})
            budgets += 1
    for category, amount in BUDGET_FIXED.items():
        for m in months:
            api.call("PUT", f"/budgets/{m:%Y-%m}/{categories[category]}", {"amount": fmt(amount)})
            budgets += 1
    print(f"  бюджетов: {budgets}")
    return accounts


# ---- описание сценариев и самопроверка ------------------------------------------------------

def scenario_readme(files, loaded, w) -> str:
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
        "- Повторная загрузка того же файла ничего не добавляет.", "",
    ]
    for name, title, kind in (("02-transfer-savings.csv", SAVINGS, "30 000"), ("03-transfer-credit.csv", CREDIT, "20 000")):
        account, rows = files[name]
        exp = expected_import([o for o in loaded if o.account == account], rows)
        pair = next(o for o in rows if o.transfer and o.pending)
        out_desc = "Перевод на накопительный счёт" if account == SAVINGS else "Погашение кредитной карты"
        lines += [
            f"## {name}: перевод между своими счетами", "",
            f"Счёт: **{title}**. Списание «{out_desc}» −{kind} ₽ от {pair.day.isoformat()} уже загружено в "
            f"«{CARD}»; зачисление приходит только в этом файле.", "",
            f"- Ожидаемый отчёт: строк {exp['totalRows']}, добавлено **{exp['imported']}**, дублей 0.",
            "- После импорта блок «Поиск переводов» найдёт **1** возможный перевод; «Проверить» → «Подтвердить».",
            f"- Проверка: в отчёте за {pair.day:%Y-%m} доходы и расходы **уменьшаются на {kind} ₽** после "
            "подтверждения: перевод не доход и не расход, хотя половины пришли в разных выписках.", "",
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
            assert_eq(f"{name}: найдено переводов", len(found), 1)
            pair = next(o for o in rows if o.transfer and o.pending)
            month = f"{pair.day:%Y-%m}"
            before = api.call("GET", f"/reports/monthly?month={month}")
            api.call("POST", "/transfers", {"outgoingTransactionId": found[0]["outgoing"]["id"],
                                            "incomingTransactionId": found[0]["incoming"]["id"]})
            after = api.call("GET", f"/reports/monthly?month={month}")
            amount = abs(pair.amount)
            assert_eq(f"{name}: расходы месяца уменьшились на сумму перевода",
                      Decimal(before["expense"]) - Decimal(after["expense"]), amount)
            assert_eq(f"{name}: доходы месяца уменьшились на сумму перевода",
                      Decimal(before["income"]) - Decimal(after["income"]), amount)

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
    p.add_argument("--out", default="demo-data", help="каталог для CSV-выписок и README")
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
    (out / "README.md").write_text(scenario_readme(files, loaded, w), encoding="utf-8")

    api = Api(args.base_url)
    email = f"demo-{uuid.uuid4().hex[:8]}@example.com" if args.unique_user or args.selfcheck else args.email
    api.sign_in(email, args.password)
    print(f"Пользователь {email} (пароль {args.password}); период {w['start']} – {today}")
    accounts = seed(api, ops, loaded, w)
    if args.selfcheck:
        selfcheck(api, ops, loaded, files, accounts, w)
    print(f"\nВыписки для загрузки: {out.resolve()}\n  " + "\n  ".join(files) + "\n  README.md (ожидаемые результаты)")


if __name__ == "__main__":
    try:
        main()
    except ApiError as e:
        sys.exit(f"Ошибка API: {e}")
