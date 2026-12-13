package com.lazyledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CategoryApiTest extends IntegrationTestBase {

    @Test
    @DisplayName("CAT-001: создание категории расхода")
    void create() throws Exception {
        post(newUser().token(), "/api/categories", body("name", "Еда", "type", "EXPENSE"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Еда"))
                .andExpect(jsonPath("$.type").value("EXPENSE"));
    }

    @Test
    @DisplayName("CAT-001: имя уникально без учёта регистра независимо от типа")
    void duplicateName() throws Exception {
        TestUser user = newUser();
        createCategory(user, "Еда", "EXPENSE");
        post(user.token(), "/api/categories", body("name", "еда", "type", "INCOME"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CATEGORY_NAME_TAKEN"));
    }

    @Test
    @DisplayName("CAT-001: неизвестный тип и пустое имя дают VALIDATION_ERROR")
    void invalidInput() throws Exception {
        TestUser user = newUser();
        post(user.token(), "/api/categories", body("name", "Еда", "type", "OTHER"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        post(user.token(), "/api/categories", body("name", " ", "type", "EXPENSE"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        post(user.token(), "/api/categories", body("name", "Еда"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    @DisplayName("CAT-002: доходы раньше расходов, внутри типа по имени без учёта регистра")
    void listOrderAndFilter() throws Exception {
        TestUser user = newUser();
        createCategory(user, "транспорт", "EXPENSE");
        createCategory(user, "Зарплата", "INCOME");
        createCategory(user, "Еда", "EXPENSE");
        createCategory(user, "Аванс", "INCOME");
        createCategory(user, "Жильё", "EXPENSE");

        get(user.token(), "/api/categories")
                .andExpect(jsonPath("$", hasSize(5)))
                .andExpect(jsonPath("$[0].name").value("Аванс"))
                .andExpect(jsonPath("$[1].name").value("Зарплата"))
                .andExpect(jsonPath("$[2].name").value("Еда"))
                .andExpect(jsonPath("$[3].name").value("Жильё"))
                .andExpect(jsonPath("$[4].name").value("транспорт"));
        get(user.token(), "/api/categories?type=EXPENSE").andExpect(jsonPath("$", hasSize(3)));
        get(user.token(), "/api/categories?type=BAD").andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("CAT-003: переименование в занятое имя даёт 409")
    void renameConflict() throws Exception {
        TestUser user = newUser();
        createCategory(user, "Еда", "EXPENSE");
        UUID transport = createCategory(user, "Транспорт", "EXPENSE");
        patch(user.token(), "/api/categories/" + transport, body("name", "еда"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CATEGORY_NAME_TAKEN"));
        patch(user.token(), "/api/categories/" + transport, body("name", "Проезд"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Проезд"));
    }

    @Test
    @DisplayName("CAT-003: поле type в запросе переименования даёт 400")
    void renameWithTypeRejected() throws Exception {
        TestUser user = newUser();
        UUID id = createCategory(user, "Еда", "EXPENSE");
        patch(user.token(), "/api/categories/" + id, body("name", "Еда2", "type", "INCOME"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    @DisplayName("CAT-004: удаление категории обнуляет категорию операций и удаляет правила и бюджеты")
    void deleteCascades() throws Exception {
        TestUser user = newUser();
        UUID account = createAccount(user, "Счёт");
        UUID category = createCategory(user, "Еда", "EXPENSE");
        UUID other = createCategory(user, "Другое", "EXPENSE");
        UUID imp = insertImport(user, account, 5);
        UUID[] tx = new UUID[5];
        for (int i = 0; i < 5; i++) {
            tx[i] = insertTx(user, account, imp, "2026-09-0" + (i + 1), "-10.00", "покупка " + i);
            jdbc.update("update transactions set category_id = ? where id = ?", category, tx[i]);
        }
        UUID untouched = insertTx(user, account, imp, "2026-09-09", "-1.00", "другая");
        jdbc.update("update transactions set category_id = ? where id = ?", other, untouched);
        UUID rule = createRule(user, "еда", category);
        jdbc.update("insert into budgets (user_id, category_id, month, amount) values (?, ?, ?, 1000)",
                user.id(), category, LocalDate.of(2026, 9, 1));

        delete(user.token(), "/api/categories/" + category).andExpect(status().isNoContent());

        for (UUID id : tx) {
            assertThat(categoryOf(id)).isNull();
        }
        assertThat(categoryOf(untouched)).isEqualTo(other);
        assertThat(jdbc.queryForObject("select count(*) from category_rules where id = ?", Long.class, rule)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from budgets where category_id = ?", Long.class, category)).isZero();
    }

    @Test
    @DisplayName("CAT-004: удаление чужой категории даёт 404")
    void deleteForeign() throws Exception {
        UUID id = createCategory(newUser(), "Чужая", "EXPENSE");
        delete(newUser().token(), "/api/categories/" + id).andExpect(status().isNotFound());
    }
}
