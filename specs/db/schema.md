# Схема БД (PostgreSQL 16)

Схема меняется только миграциями Flyway (`backend/src/main/resources/db/migration`). Первая миграция `V1__init.sql` должна воспроизводить DDL ниже. Расхождение между этим документом и миграциями считается дефектом.

Общие правила:
- Первичные ключи `uuid`, генерируются на стороне БД (`gen_random_uuid()`).
- Суммы `NUMERIC(14,2)`.
- Время создания `timestamptz`, значение по умолчанию `now()`.
- Каждая таблица с пользовательскими данными содержит `user_id`; все запросы приложения фильтруют по нему.
- Уникальность имён без учёта регистра обеспечивается уникальными индексами по `lower(name)`.

## ER-диаграмма

```mermaid
erDiagram
    users ||--o{ accounts : owns
    users ||--o{ categories : owns
    users ||--o{ category_rules : owns
    users ||--o{ imports : owns
    users ||--o{ transactions : owns
    users ||--o{ budgets : owns
    users ||--o{ transfers : owns
    accounts ||--o{ transactions : contains
    accounts ||--o{ imports : receives
    imports ||--o{ transactions : created
    categories ||--o{ transactions : classifies
    categories ||--o{ category_rules : target
    categories ||--o{ budgets : planned
    transactions ||--o| transfers : outgoing
    transactions ||--o| transfers : incoming
```

## DDL

```sql
CREATE TABLE users (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    email         varchar(254) NOT NULL,
    password_hash varchar(255) NOT NULL, -- закодированная строка Argon2id: $argon2id$v=19$m=...,t=...,p=...$salt$hash
    CONSTRAINT users_password_hash_argon2id CHECK (password_hash LIKE '$argon2id$%'),
    created_at    timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT users_email_lower CHECK (email = lower(email))
);
CREATE UNIQUE INDEX users_email_uk ON users (email);

CREATE TABLE accounts (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    uuid         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    name       varchar(100) NOT NULL,
    created_at timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT accounts_name_not_blank CHECK (length(btrim(name)) > 0)
);
CREATE UNIQUE INDEX accounts_user_name_uk ON accounts (user_id, lower(name));

CREATE TABLE categories (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    uuid         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    name       varchar(100) NOT NULL,
    type       varchar(7)   NOT NULL,
    created_at timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT categories_type_chk CHECK (type IN ('INCOME', 'EXPENSE')),
    CONSTRAINT categories_name_not_blank CHECK (length(btrim(name)) > 0)
);
CREATE UNIQUE INDEX categories_user_name_uk ON categories (user_id, lower(name));
CREATE TABLE category_rules (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     uuid         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    pattern     varchar(200) NOT NULL,
    category_id uuid         NOT NULL REFERENCES categories (id) ON DELETE CASCADE,
    position    integer      NOT NULL,
    created_at  timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT rules_pattern_not_blank CHECK (length(btrim(pattern)) > 0),
    CONSTRAINT rules_position_positive CHECK (position >= 1)
);
-- Уникальность позиции проверяется отложенно, чтобы можно было переставлять правила в одной транзакции.
ALTER TABLE category_rules
    ADD CONSTRAINT rules_user_position_uk UNIQUE (user_id, position) DEFERRABLE INITIALLY DEFERRED;
CREATE INDEX rules_category_idx ON category_rules (category_id);

CREATE TABLE imports (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id             uuid         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    account_id          uuid         NOT NULL REFERENCES accounts (id) ON DELETE CASCADE,
    file_name           varchar(255) NOT NULL,
    period_from         date         NOT NULL,
    period_to           date         NOT NULL,
    total_rows          integer      NOT NULL,
    imported            integer      NOT NULL,
    skipped_duplicates  integer      NOT NULL,
    categorized_by_rules integer     NOT NULL,
    unmatched_existing  integer      NOT NULL,
    created_at          timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT imports_period_chk CHECK (period_from <= period_to),
    CONSTRAINT imports_counts_chk CHECK (
        total_rows >= 1 AND imported >= 0 AND skipped_duplicates >= 0
        AND imported + skipped_duplicates = total_rows
        AND categorized_by_rules BETWEEN 0 AND imported
        AND unmatched_existing >= 0)
);
CREATE INDEX imports_user_created_idx ON imports (user_id, created_at DESC);
CREATE INDEX imports_account_idx ON imports (account_id);

CREATE TABLE transactions (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     uuid          NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    account_id  uuid          NOT NULL REFERENCES accounts (id) ON DELETE CASCADE,
    import_id   uuid          NOT NULL REFERENCES imports (id) ON DELETE CASCADE,
    booked_on   date          NOT NULL,
    amount      numeric(14,2) NOT NULL,
    description varchar(500)  NOT NULL,
    category_id uuid          REFERENCES categories (id) ON DELETE SET NULL,
    created_at  timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT transactions_amount_nonzero CHECK (amount <> 0),
    CONSTRAINT transactions_description_not_blank CHECK (length(btrim(description)) > 0)
);
-- Основные запросы: список по пользователю и дате, отчёты по месяцу, поиск дублей по ключу.
CREATE INDEX transactions_user_date_idx ON transactions (user_id, booked_on DESC, id DESC);
CREATE INDEX transactions_account_key_idx ON transactions (account_id, booked_on, amount, description);
CREATE INDEX transactions_category_idx ON transactions (category_id);
CREATE INDEX transactions_import_idx ON transactions (import_id);

CREATE TABLE transfers (
    id                      uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id                 uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    outgoing_transaction_id uuid        NOT NULL REFERENCES transactions (id) ON DELETE CASCADE,
    incoming_transaction_id uuid        NOT NULL REFERENCES transactions (id) ON DELETE CASCADE,
    created_at              timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT transfers_distinct_chk CHECK (outgoing_transaction_id <> incoming_transaction_id),
    CONSTRAINT transfers_outgoing_uk UNIQUE (outgoing_transaction_id),
    CONSTRAINT transfers_incoming_uk UNIQUE (incoming_transaction_id)
);
CREATE INDEX transfers_user_idx ON transfers (user_id);

CREATE TABLE budgets (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     uuid          NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    category_id uuid          NOT NULL REFERENCES categories (id) ON DELETE CASCADE,
    month       date          NOT NULL,
    amount      numeric(14,2) NOT NULL,
    created_at  timestamptz   NOT NULL DEFAULT now(),
    updated_at  timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT budgets_amount_positive CHECK (amount > 0),
    CONSTRAINT budgets_month_first_day CHECK (month = date_trunc('month', month)::date),
    CONSTRAINT budgets_month_category_uk UNIQUE (user_id, month, category_id)
);
CREATE INDEX budgets_category_idx ON budgets (category_id);
```

## Инварианты, которые проверяет приложение (не выражены в DDL)

| Инвариант | Где проверяется |
|---|---|
| `account`, `category`, `import`, `transaction` в одной записи принадлежат одному `user_id` | Сервисный слой: объекты загружаются по `(id, user_id)`; нарушение даёт 404 |
| Тип категории совпадает со знаком суммы операции (`EXPENSE` и `amount < 0`, `INCOME` и `amount > 0`) | Назначение категории вручную, правила при импорте и в `apply` |
| Операция в переводе не имеет категории | Создание перевода сбрасывает категории; назначение категории запрещено |
| В переводе операции на разных счетах и `outgoing.amount = -incoming.amount`, `outgoing.amount < 0` | Создание перевода |
| Бюджет только для категории типа `EXPENSE` | `PUT /api/budgets/...` |
| `position` правил идёт без пропусков с 1 | Создание, удаление, перестановка правил |
| Импорт в один счёт сериализован | `SELECT ... FOR UPDATE` по строке счёта в начале транзакции импорта (JPA: `@Lock(PESSIMISTIC_WRITE)`) |

## Соответствие JPA

- Сущности: `UserEntity`, `AccountEntity`, `CategoryEntity`, `CategoryRuleEntity`, `ImportEntity`, `TransactionEntity`, `TransferEntity`, `BudgetEntity`; репозитории Spring Data JPA.
- `ddl-auto=validate`: типы колонок должны совпадать с отображением (`numeric(14,2)` с `BigDecimal`, `date` с `LocalDate`, `timestamptz` с `Instant`, `uuid` с `UUID`). Месяц бюджета хранится как `LocalDate` первого числа.
- `DEFAULT gen_random_uuid()` остаётся запасным значением в БД; приложение задаёт `id` само.
- Связи с `ON DELETE CASCADE` / `SET NULL` в JPA описываются без `CascadeType.REMOVE`; для их обработки используются массовые `@Modifying`-запросы.

## Ключевые запросы

Поиск дубликатов при импорте: для счёта и диапазона дат `[periodFrom, periodTo]` сгруппировать существующие операции по `(booked_on, amount, description)` с `count(*)`; индекс `transactions_account_key_idx`.

Сумма расходов по категориям за месяц `[from, to]` (используется отчётом и бюджетом): операции с `amount < 0`, `booked_on BETWEEN from AND to`, не входящие в переводы:

```sql
SELECT t.category_id, SUM(-t.amount) AS spent, COUNT(*) AS cnt
FROM transactions t
WHERE t.user_id = :userId
  AND t.amount < 0
  AND t.booked_on BETWEEN :from AND :to
  AND NOT EXISTS (SELECT 1 FROM transfers tr
                  WHERE tr.outgoing_transaction_id = t.id OR tr.incoming_transaction_id = t.id)
GROUP BY t.category_id;
```

Доходы считаются аналогично при `amount > 0` и `SUM(t.amount)`.
