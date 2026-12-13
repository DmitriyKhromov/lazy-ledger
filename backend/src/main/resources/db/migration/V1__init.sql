-- Схема описана в specs/db/schema.md; изменения вносятся синхронно с документом (NFR-005).

CREATE TABLE users (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    email         varchar(254) NOT NULL,
    password_hash varchar(255) NOT NULL, -- закодированная строка Argon2id
    created_at    timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT users_password_hash_argon2id CHECK (password_hash LIKE '$argon2id$%'),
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
    id                   uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id              uuid         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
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
