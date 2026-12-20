-- Общий счёт: владельцы, приглашения, контур категорий/правил/бюджета, журнал.
-- Целевая схема: specs/db/schema.md.

ALTER TABLE accounts ADD COLUMN kind varchar(8);
UPDATE accounts SET kind = 'PERSONAL';
ALTER TABLE accounts ALTER COLUMN kind SET NOT NULL;
ALTER TABLE accounts ADD CONSTRAINT accounts_kind_chk CHECK (kind IN ('PERSONAL', 'SHARED'));

CREATE TABLE account_members (
    account_id uuid        NOT NULL REFERENCES accounts (id) ON DELETE CASCADE,
    user_id    uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    joined_at  timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (account_id, user_id)
);
CREATE INDEX account_members_user_idx ON account_members (user_id);

INSERT INTO account_members (account_id, user_id, joined_at)
SELECT id, user_id, created_at FROM accounts;

DROP INDEX accounts_user_name_uk;
ALTER TABLE accounts DROP COLUMN user_id;

ALTER TABLE categories ADD COLUMN account_id uuid REFERENCES accounts (id) ON DELETE CASCADE;
ALTER TABLE categories ALTER COLUMN user_id DROP NOT NULL;
ALTER TABLE categories ADD CONSTRAINT categories_contour_chk CHECK (
    (user_id IS NOT NULL AND account_id IS NULL) OR (user_id IS NULL AND account_id IS NOT NULL));
DROP INDEX categories_user_name_uk;
CREATE UNIQUE INDEX categories_user_name_uk ON categories (user_id, lower(name)) WHERE account_id IS NULL;
CREATE UNIQUE INDEX categories_account_name_uk ON categories (account_id, lower(name)) WHERE user_id IS NULL;

ALTER TABLE category_rules DROP CONSTRAINT rules_user_position_uk;
ALTER TABLE category_rules ADD COLUMN account_id uuid REFERENCES accounts (id) ON DELETE CASCADE;
ALTER TABLE category_rules ALTER COLUMN user_id DROP NOT NULL;
ALTER TABLE category_rules ADD CONSTRAINT rules_contour_chk CHECK (
    (user_id IS NOT NULL AND account_id IS NULL) OR (user_id IS NULL AND account_id IS NOT NULL));
CREATE UNIQUE INDEX rules_user_position_uk ON category_rules (user_id, position) WHERE account_id IS NULL;
CREATE UNIQUE INDEX rules_account_position_uk ON category_rules (account_id, position) WHERE user_id IS NULL;

ALTER TABLE imports RENAME COLUMN user_id TO created_by_user_id;
ALTER TABLE imports ALTER COLUMN created_by_user_id DROP NOT NULL;
ALTER TABLE imports DROP CONSTRAINT imports_user_id_fkey;
ALTER TABLE imports
    ADD CONSTRAINT imports_created_by_user_id_fkey
    FOREIGN KEY (created_by_user_id) REFERENCES users (id) ON DELETE SET NULL;
DROP INDEX imports_user_created_idx;
DROP INDEX imports_account_idx;
CREATE INDEX imports_account_created_idx ON imports (account_id, created_at DESC);
CREATE INDEX imports_created_by_idx ON imports (created_by_user_id, created_at DESC);

DROP INDEX transactions_user_date_idx;
ALTER TABLE transactions DROP COLUMN user_id;
CREATE INDEX transactions_account_date_idx ON transactions (account_id, booked_on DESC, id DESC);

ALTER TABLE budgets ADD COLUMN account_id uuid REFERENCES accounts (id) ON DELETE CASCADE;
ALTER TABLE budgets ALTER COLUMN user_id DROP NOT NULL;
ALTER TABLE budgets DROP CONSTRAINT budgets_month_category_uk;
ALTER TABLE budgets ADD CONSTRAINT budgets_contour_chk CHECK (
    (user_id IS NOT NULL AND account_id IS NULL) OR (user_id IS NULL AND account_id IS NOT NULL));
CREATE UNIQUE INDEX budgets_user_month_category_uk ON budgets (user_id, month, category_id) WHERE account_id IS NULL;
CREATE UNIQUE INDEX budgets_account_month_category_uk ON budgets (account_id, month, category_id) WHERE user_id IS NULL;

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
