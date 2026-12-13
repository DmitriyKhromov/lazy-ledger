package com.lazyledger;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class RuleApiTest extends IntegrationTestBase {

    @Test
    @DisplayName("RUL-001: новое правило добавляется в конец, position равен числу правил + 1")
    void createAppendsToEnd() throws Exception {
        TestUser user = newUser();
        UUID coffee = createCategory(user, "Кофе", "EXPENSE");
        post(user.token(), "/api/rules", body("pattern", "кофе", "categoryId", coffee.toString()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.position").value(1))
                .andExpect(jsonPath("$.categoryName").value("Кофе"));
        post(user.token(), "/api/rules", body("pattern", "латте", "categoryId", coffee.toString()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.position").value(2));
    }

    @Test
    @DisplayName("RUL-001: чужая категория даёт 404, пустой pattern даёт 400")
    void createValidation() throws Exception {
        TestUser user = newUser();
        UUID foreign = createCategory(newUser(), "Чужая", "EXPENSE");
        post(user.token(), "/api/rules", body("pattern", "x", "categoryId", foreign.toString()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        UUID own = createCategory(user, "Своя", "EXPENSE");
        post(user.token(), "/api/rules", body("pattern", "  ", "categoryId", own.toString()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        post(user.token(), "/api/rules", body("pattern", "x"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    @DisplayName("RUL-002: список по возрастанию position, изменение pattern и категории")
    void listAndUpdate() throws Exception {
        TestUser user = newUser();
        UUID food = createCategory(user, "Еда", "EXPENSE");
        UUID transport = createCategory(user, "Транспорт", "EXPENSE");
        UUID first = createRule(user, "пятёрочка", food);
        createRule(user, "метро", transport);

        get(user.token(), "/api/rules")
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].pattern").value("пятёрочка"))
                .andExpect(jsonPath("$[1].pattern").value("метро"));

        patch(user.token(), "/api/rules/" + first, body("pattern", "магнит", "categoryId", transport.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pattern").value("магнит"))
                .andExpect(jsonPath("$.categoryId").value(transport.toString()))
                .andExpect(jsonPath("$.position").value(1));
        patch(user.token(), "/api/rules/" + first, "{}").andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("RUL-002: после удаления правила позиции остальных идут без пропусков в прежнем порядке")
    void deleteRenumbers() throws Exception {
        TestUser user = newUser();
        UUID category = createCategory(user, "Еда", "EXPENSE");
        createRule(user, "a", category);
        UUID second = createRule(user, "b", category);
        createRule(user, "c", category);

        delete(user.token(), "/api/rules/" + second).andExpect(status().isNoContent());

        get(user.token(), "/api/rules")
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].pattern").value("a"))
                .andExpect(jsonPath("$[0].position").value(1))
                .andExpect(jsonPath("$[1].pattern").value("c"))
                .andExpect(jsonPath("$[1].position").value(2));
    }

    @Test
    @DisplayName("RUL-003: изменение порядка задаёт позиции по порядку массива")
    void reorder() throws Exception {
        TestUser user = newUser();
        UUID category = createCategory(user, "Еда", "EXPENSE");
        UUID a = createRule(user, "a", category);
        UUID b = createRule(user, "b", category);
        UUID c = createRule(user, "c", category);

        put(user.token(), "/api/rules/order", body("ruleIds", List.of(c.toString(), a.toString(), b.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(c.toString()))
                .andExpect(jsonPath("$[0].position").value(1))
                .andExpect(jsonPath("$[1].id").value(a.toString()))
                .andExpect(jsonPath("$[1].position").value(2))
                .andExpect(jsonPath("$[2].id").value(b.toString()))
                .andExpect(jsonPath("$[2].position").value(3));
        get(user.token(), "/api/rules").andExpect(jsonPath("$[0].id").value(c.toString()));
    }

    @Test
    @DisplayName("RUL-003: неполный список, чужие и повторяющиеся id дают 400 INVALID_RULE_ORDER")
    void reorderInvalid() throws Exception {
        TestUser user = newUser();
        UUID category = createCategory(user, "Еда", "EXPENSE");
        UUID a = createRule(user, "a", category);
        UUID b = createRule(user, "b", category);
        TestUser stranger = newUser();
        UUID foreignRule = createRule(stranger, "z", createCategory(stranger, "Чужая", "EXPENSE"));

        put(user.token(), "/api/rules/order", body("ruleIds", List.of(a.toString())))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_RULE_ORDER"));
        put(user.token(), "/api/rules/order", body("ruleIds", List.of(a.toString(), a.toString())))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_RULE_ORDER"));
        put(user.token(), "/api/rules/order", body("ruleIds", List.of(a.toString(), b.toString(), foreignRule.toString())))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_RULE_ORDER"));
        put(user.token(), "/api/rules/order", "{}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }
}
