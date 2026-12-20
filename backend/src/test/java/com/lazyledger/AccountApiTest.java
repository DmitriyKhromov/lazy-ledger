package com.lazyledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AccountApiTest extends IntegrationTestBase {

    @Test
    @DisplayName("ACC-001: создание счёта обрезает пробелы в имени")
    void create() throws Exception {
        TestUser user = newUser();
        post(user.token(), "/api/accounts", body("name", "  Тинькофф  "))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Тинькофф"))
                .andExpect(jsonPath("$.kind").value("PERSONAL"))
                .andExpect(jsonPath("$.transactionCount").value(0));
    }

    @Test
    @DisplayName("ACC-001: дубликат имени без учёта регистра даёт 409 ACCOUNT_NAME_TAKEN")
    void duplicateName() throws Exception {
        TestUser user = newUser();
        createAccount(user, "Тинькофф");
        post(user.token(), "/api/accounts", body("name", "тинькофф"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ACCOUNT_NAME_TAKEN"));
    }

    @Test
    @DisplayName("ACC-001: пустое имя и имя длиннее 100 символов дают VALIDATION_ERROR")
    void invalidName() throws Exception {
        TestUser user = newUser();
        post(user.token(), "/api/accounts", body("name", "   "))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        post(user.token(), "/api/accounts", body("name", "x".repeat(101)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        post(user.token(), "/api/accounts", "{}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    @DisplayName("ACC-001: у разных пользователей могут быть счета с одинаковым именем")
    void sameNameForDifferentUsers() throws Exception {
        createAccount(newUser(), "Тинькофф");
        post(newUser().token(), "/api/accounts", body("name", "Тинькофф")).andExpect(status().isCreated());
    }

    @Test
    @DisplayName("ACC-002: список сортируется по имени без учёта регистра и содержит число операций")
    void listWithCounts() throws Exception {
        TestUser user = newUser();
        UUID b = createAccount(user, "beta");
        UUID a = createAccount(user, "Альфа");
        createAccount(user, "Gamma");
        UUID imp = insertImport(user, b, 3);
        insertTx(user, b, imp, "2026-09-01", "-10.00", "x");
        insertTx(user, b, imp, "2026-09-02", "-20.00", "y");
        insertTx(user, b, imp, "2026-09-03", "30.00", "z");

        get(user.token(), "/api/accounts")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].name").value("beta"))
                .andExpect(jsonPath("$[0].transactionCount").value(3))
                .andExpect(jsonPath("$[1].name").value("Gamma"))
                .andExpect(jsonPath("$[1].transactionCount").value(0))
                .andExpect(jsonPath("$[2].name").value("Альфа"))
                .andExpect(jsonPath("$[2].id").value(a.toString()));
    }

    @Test
    @DisplayName("ACC-002: у пользователя без счетов пустой список")
    void emptyList() throws Exception {
        get(newUser().token(), "/api/accounts").andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    @DisplayName("ACC-003: переименование в занятое имя даёт 409, в то же имя с другим регистром допустимо")
    void rename() throws Exception {
        TestUser user = newUser();
        UUID a = createAccount(user, "A");
        UUID b = createAccount(user, "B");
        patch(user.token(), "/api/accounts/" + b, body("name", "a"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACCOUNT_NAME_TAKEN"));
        patch(user.token(), "/api/accounts/" + a, body("name", "a"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("a"));
    }

    @Test
    @DisplayName("ACC-003: переименование несуществующего счёта даёт 404 NOT_FOUND")
    void renameUnknown() throws Exception {
        patch(newUser().token(), "/api/accounts/" + UUID.randomUUID(), body("name", "X"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    @DisplayName("ACC-004: удаление счёта удаляет его операции и импорты")
    void deleteCascades() throws Exception {
        TestUser user = newUser();
        UUID account = createAccount(user, "Счёт");
        UUID imp = insertImport(user, account, 2);
        insertTx(user, account, imp, "2026-09-01", "-10.00", "x");
        insertTx(user, account, imp, "2026-09-02", "-20.00", "y");

        delete(user.token(), "/api/accounts/" + account).andExpect(status().isNoContent());

        get(user.token(), "/api/accounts/" + account).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select count(*) from transactions where account_id = ?", Long.class, account)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from imports where account_id = ?", Long.class, account)).isZero();
    }

    @Test
    @DisplayName("ACC-004: удаление чужого счёта даёт 404 и ничего не удаляет")
    void deleteForeign() throws Exception {
        TestUser owner = newUser();
        UUID account = createAccount(owner, "Чужой");
        delete(newUser().token(), "/api/accounts/" + account).andExpect(status().isNotFound());
        get(owner.token(), "/api/accounts/" + account).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Невалидный UUID в пути даёт 400 VALIDATION_ERROR")
    void invalidUuid() throws Exception {
        get(newUser().token(), "/api/accounts/not-a-uuid")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }
}
