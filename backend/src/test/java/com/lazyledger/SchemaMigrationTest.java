package com.lazyledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

class SchemaMigrationTest extends IntegrationTestBase {

    @Test
    @DisplayName("NFR-005: миграции применяются на чистой БД и создают таблицы из specs/db/schema.md")
    void migrationsCreateExpectedTables() {
        List<String> tables = jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables "
                        + "WHERE table_schema = 'public' AND table_name <> 'flyway_schema_history' "
                        + "ORDER BY table_name",
                String.class);

        assertThat(tables).containsExactly(
                "account_change_reads", "account_changes", "account_invitations", "account_members",
                "accounts", "budgets", "categories", "category_rules",
                "imports", "transactions", "transfers", "users");
    }

    @Test
    @DisplayName("Схема: хэш пароля должен быть Argon2id")
    void rejectsNonArgon2Hash() {
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO users (email, password_hash) VALUES ('a@x.ru', 'plain')"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
