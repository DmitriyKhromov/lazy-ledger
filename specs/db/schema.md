# Схема БД (PostgreSQL 16)

Схема меняется только миграциями Flyway (`backend/src/main/resources/db/migration`). Целевая схема описана DDL ниже. Текущая `V1__init.sql` соответствует схеме до общего счёта; при реализации добавляется следующая миграция. Расхождение между этим документом и применёнными миграциями после реализации считается дефектом.

Общие правила:
- Первичные ключи `uuid`, генерируются на стороне БД (`gen_random_uuid()`).
- Суммы `NUMERIC(14,2)`.
- Время создания `timestamptz`, значение по умолчанию `now()`.
- Личные категории, правила и бюджеты содержат `user_id` и пустой `account_id`. Данные контура общего счёта содержат `account_id` и пустой `user_id`.
- Доступ к счёту задаётся таблицей `account_members`. У личного счёта один владелец, у общего один или два.
- Уникальность имён без учёта регистра обеспечивается уникальными индексами по `lower(name)` внутри контура. Уникальность имени счёта среди всех счетов, которые видит пользователь, проверяет приложение.

## ER-диаграмма

```mermaid
erDiagram
    users ||--o{ account_members : owns
    accounts ||--o{ account_members : has
    accounts ||--o{ account_invitations : invites
    users ||--o{ account_invitations : sends
    users ||--o{ categories : owns
    accounts ||--o{ categories : contour
    users ||--o{ category_rules : owns
    accounts ||--o{ category_rules : contour
    users ||--o{ imports : uploaded
    users ||--o{ transfers : owns
    users ||--o{ budgets : owns
    accounts ||--o{ budgets : contour
    accounts ||--o{ transactions : contains
    accounts ||--o{ imports : receives
    accounts ||--o{ account_changes : logs
    accounts ||--o{ account_change_reads : reads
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
    name       varchar(100) NOT NULL,
    kind       varchar(8)   NOT NULL,
    created_at timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT accounts_name_not_blank CHECK (length(btrim(name)) > 0),
    CONSTRAINT accounts_kind_chk CHECK (kind IN ('PERSONAL', 'SHARED'))
);

CREATE TABLE account_members (
    account_id uuid        NOT NULL REFERENCES accounts (id) ON DELETE CASCADE,
    user_id    uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    joined_at  timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (account_id, user_id)
);
CREATE INDEX account_members_user_idx ON account_members (user_id);

CREATE TABLE account_invitations (
    id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    account_id      uuid        NOT NULL REFERENCES accounts (id) ON DELETE CASCADE,
    inviter_user_id uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    invitee_user_id uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    status          varchar(10) NOT NULL,
    created_at      timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT invitations_status_chk CHECK (status IN ('PENDING', 'ACCEPTED', 'DECLINED', 'CANCELLED')),
    CONSTRAINT invitations_distinct_chk CHECK (inviter_user_id <> invitee_user_id)
);
CREATE UNIQUE INDEX invitations_pending_account_uk ON account_invitations (account_id) WHERE status = 'PENDING';
CREATE INDEX invitations_invitee_idx ON account_invitations (invitee_user_id, created_at DESC);

CREATE TABLE categories (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    uuid         REFERENCES users (id) ON DELETE CASCADE,
    account_id uuid         REFERENCES accounts (id) ON DELETE CASCADE,
    name       varchar(100) NOT NULL,
    type       varchar(7)   NOT NULL,
    created_at timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT categories_type_chk CHECK (type IN ('INCOME', 'EXPENSE')),
    CONSTRAINT categories_name_not_blank CHECK (length(btrim(name)) > 0),
    CONSTRAINT categories_contour_chk CHECK (
        (user_id IS NOT NULL AND account_id IS NULL) OR (user_id IS NULL AND account_id IS NOT NULL))
);
CREATE UNIQUE INDEX categories_user_name_uk ON categories (user_id, lower(name)) WHERE account_id IS NULL;
CREATE UNIQUE INDEX categories_account_name_uk ON categories (account_id, lower(name)) WHERE user_id IS NULL;

CREATE TABLE category_rules (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     uuid         REFERENCES users (id) ON DELETE CASCADE,
    account_id  uuid         REFERENCES accounts (id) ON DELETE CASCADE,
    pattern     varchar(200) NOT NULL,
    category_id uuid         NOT NULL REFERENCES categories (id) ON DELETE CASCADE,
    position    integer      NOT NULL,
    created_at  timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT rules_pattern_not_blank CHECK (length(btrim(pattern)) > 0),
    CONSTRAINT rules_position_positive CHECK (position >= 1),
    CONSTRAINT rules_contour_chk CHECK (
        (user_id IS NOT NULL AND account_id IS NULL) OR (user_id IS NULL AND account_id IS NOT NULL))
);
CREATE UNIQUE INDEX rules_user_position_uk ON category_rules (user_id, position) WHERE account_id IS NULL;
CREATE UNIQUE INDEX rules_account_position_uk ON category_rules (account_id, position) WHERE user_id IS NULL;
CREATE INDEX rules_category_idx ON category_rules (category_id);

CREATE TABLE imports (
    id                   uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    created_by_user_id   uuid         REFERENCES users (id) ON DELETE SET NULL,
    account_id           uuid         NOT NULL REFERENCES accounts (id) ON DELETE CASCADE,
    file_name            varchar(255) NOT NULL,
    period_from          date         NOT NULL,
    period_to            date         NOT NULL,
    total_rows           integer      NOT NULL,
    imported             integer      NOT NULL,
    skipped_duplicates   integer      NOT NULL,
    categorized_by_rules integer      NOT NULL,
    unmatched_existing   integer      NOT NULL,
    created_at           timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT imports_period_chk CHECK (period_from <= period_to),
    CONSTRAINT imports_counts_chk CHECK (
        total_rows >= 1 AND imported >= 0 AND skipped_duplicates >= 0
        AND imported + skipped_duplicates = total_rows
        AND categorized_by_rules BETWEEN 0 AND imported
        AND unmatched_existing >= 0)
);
CREATE INDEX imports_account_created_idx ON imports (account_id, created_at DESC);
CREATE INDEX imports_created_by_idx ON imports (created_by_user_id, created_at DESC);

CREATE TABLE transactions (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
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
CREATE INDEX transactions_account_date_idx ON transactions (account_id, booked_on DESC, id DESC);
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
    user_id     uuid          REFERENCES users (id) ON DELETE CASCADE,
    account_id  uuid          REFERENCES accounts (id) ON DELETE CASCADE,
    category_id uuid          NOT NULL REFERENCES categories (id) ON DELETE CASCADE,
    month       date          NOT NULL,
    amount      numeric(14,2) NOT NULL,
    created_at  timestamptz   NOT NULL DEFAULT now(),
    updated_at  timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT budgets_amount_positive CHECK (amount > 0),
    CONSTRAINT budgets_month_first_day CHECK (month = date_trunc('month', month)::date),
    CONSTRAINT budgets_contour_chk CHECK (
        (user_id IS NOT NULL AND account_id IS NULL) OR (user_id IS NULL AND account_id IS NOT NULL))
);
CREATE UNIQUE INDEX budgets_user_month_category_uk ON budgets (user_id, month, category_id) WHERE account_id IS NULL;
CREATE UNIQUE INDEX budgets_account_month_category_uk ON budgets (account_id, month, category_id) WHERE user_id IS NULL;
CREATE INDEX budgets_category_idx ON budgets (category_id);

CREATE TABLE account_changes (
    id             uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    account_id     uuid         NOT NULL REFERENCES accounts (id) ON DELETE CASCADE,
    actor_user_id  uuid         REFERENCES users (id) ON DELETE SET NULL,
    action         varchar(32)  NOT NULL,
    summary        varchar(500) NOT NULL,
    import_id      uuid         REFERENCES imports (id) ON DELETE SET NULL,
    affected_count integer,
    created_at     timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT account_changes_affected_chk CHECK (affected_count IS NULL OR affected_count >= 0)
);
CREATE INDEX account_changes_account_created_idx ON account_changes (account_id, created_at DESC, id DESC);

CREATE TABLE account_change_reads (
    account_id   uuid        NOT NULL REFERENCES accounts (id) ON DELETE CASCADE,
    user_id      uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    last_read_at timestamptz NOT NULL,
    PRIMARY KEY (account_id, user_id)
);
```

Отложенная уникальность позиции правил больше не выражается одним ограничением на пользователя: уникальные частичные индексы не DEFERRABLE. Перестановка правил выполняется так, чтобы промежуточные позиции не нарушали уникальность, либо через временный сдвиг позиций в той же транзакции с отложенной проверкой на уровне приложения. Если нужна отложенная проверка в БД, реализация может заменить частичный уникальный индекс ограничением `EXCLUDE` или проверкой в сервисе; инвариант «позиции 1..N без пропусков внутри контура» обязателен.

## Инварианты, которые проверяет приложение (не выражены в DDL)

| Инвариант | Где проверяется |
|---|---|
| Личный счёт имеет ровно одного владельца; общий счёт имеет одного или двух владельцев | Создание счёта, принятие приглашения, выход |
| Имя счёта уникально среди всех счетов, которые видит каждый владелец | Создание, переименование, принятие приглашения |
| Пользователь видит счёт, если он есть в `account_members` | Все запросы к счёту и его данным; иначе 404 |
| Категория операции принадлежит контуру счёта: личная категория для личного счёта, категория этого общего счёта для общего | Назначение категории, правила |
| Правило и его категория принадлежат одному контуру | Создание и изменение правила |
| Тип категории совпадает со знаком суммы операции (`EXPENSE` и `amount < 0`, `INCOME` и `amount > 0`) | Назначение категории вручную, правила при импорте и в `apply` |
| Операция в переводе не имеет категории | Создание перевода сбрасывает категории; назначение категории запрещено |
| В переводе операции на разных личных счетах одного пользователя и `outgoing.amount = -incoming.amount`, `outgoing.amount < 0` | Создание перевода |
| Операция общего счёта не входит в перевод | Создание перевода, автопоиск |
| Бюджет только для категории типа `EXPENSE` того же контура | `PUT /api/budgets/...` |
| `position` правил идёт без пропусков с 1 внутри контура | Создание, удаление, перестановка правил |
| Импорт в один счёт сериализован | `SELECT ... FOR UPDATE` по строке счёта в начале транзакции импорта (JPA: `@Lock(PESSIMISTIC_WRITE)` по `id`) |
| На общем счёте не больше одного приглашения в статусе `PENDING` | Создание приглашения |
| Журнал пишется только для общего счёта | Успешные изменяющие запросы контура общего счёта |

## Соответствие JPA

- Сущности: `UserEntity`, `AccountEntity`, `AccountMemberEntity`, `AccountInvitationEntity`, `CategoryEntity`, `CategoryRuleEntity`, `ImportEntity`, `TransactionEntity`, `TransferEntity`, `BudgetEntity`, `AccountChangeEntity`, `AccountChangeReadEntity`; репозитории Spring Data JPA.
- `ddl-auto=validate`: типы колонок должны совпадать с отображением (`numeric(14,2)` с `BigDecimal`, `date` с `LocalDate`, `timestamptz` с `Instant`, `uuid` с `UUID`). Месяц бюджета хранится как `LocalDate` первого числа.
- `DEFAULT gen_random_uuid()` остаётся запасным значением в БД; приложение задаёт `id` само.
- Связи с `ON DELETE CASCADE` / `SET NULL` в JPA описываются без `CascadeType.REMOVE`; для их обработки используются массовые `@Modifying`-запросы.

## Ключевые запросы

Поиск дубликатов при импорте: для счёта и диапазона дат `[periodFrom, periodTo]` сгруппировать существующие операции по `(booked_on, amount, description)` с `count(*)`; индекс `transactions_account_key_idx`.

Сумма расходов по категориям за месяц `[from, to]` для личного контура: операции на личных счетах пользователя с `amount < 0`, `booked_on BETWEEN from AND to`, не входящие в переводы:

```sql
SELECT t.category_id, SUM(-t.amount) AS spent, COUNT(*) AS cnt
FROM transactions t
JOIN accounts a ON a.id = t.account_id
JOIN account_members m ON m.account_id = a.id
WHERE m.user_id = :userId
  AND a.kind = 'PERSONAL'
  AND t.amount < 0
  AND t.booked_on BETWEEN :from AND :to
  AND NOT EXISTS (SELECT 1 FROM transfers tr
                  WHERE tr.outgoing_transaction_id = t.id OR tr.incoming_transaction_id = t.id)
GROUP BY t.category_id;
```

Для контура общего счёта фильтр: `t.account_id = :accountId` и проверка членства текущего пользователя. Переводов у операций общего счёта нет.

Доходы считаются аналогично при `amount > 0` и `SUM(t.amount)`.
