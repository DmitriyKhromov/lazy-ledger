package com.lazyledger;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TenantIsolationTest extends IntegrationTestBase {

    @Test
    @DisplayName("AUTH-005: чужой счёт недоступен ни для чтения, ни для изменения, ни для удаления")
    void foreignAccount() throws Exception {
        TestUser owner = newUser();
        TestUser stranger = newUser();
        UUID account = createAccount(owner, "Счёт владельца");

        get(stranger.token(), "/api/accounts/" + account)
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        patch(stranger.token(), "/api/accounts/" + account, body("name", "Взлом")).andExpect(status().isNotFound());
        delete(stranger.token(), "/api/accounts/" + account).andExpect(status().isNotFound());
        get(stranger.token(), "/api/accounts").andExpect(jsonPath("$", hasSize(0)));
        get(owner.token(), "/api/accounts/" + account).andExpect(jsonPath("$.name").value("Счёт владельца"));
    }

    @Test
    @DisplayName("AUTH-005: чужая категория не видна, не переименовывается и не используется в правилах")
    void foreignCategory() throws Exception {
        TestUser owner = newUser();
        TestUser stranger = newUser();
        UUID category = createCategory(owner, "Еда", "EXPENSE");

        get(stranger.token(), "/api/categories").andExpect(jsonPath("$", hasSize(0)));
        patch(stranger.token(), "/api/categories/" + category, body("name", "Взлом")).andExpect(status().isNotFound());
        post(stranger.token(), "/api/rules", body("pattern", "x", "categoryId", category.toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("AUTH-005: чужое правило недоступно для изменения и удаления")
    void foreignRule() throws Exception {
        TestUser owner = newUser();
        TestUser stranger = newUser();
        UUID rule = createRule(owner, "кофе", createCategory(owner, "Кофе", "EXPENSE"));

        get(stranger.token(), "/api/rules").andExpect(jsonPath("$", hasSize(0)));
        patch(stranger.token(), "/api/rules/" + rule, body("pattern", "взлом")).andExpect(status().isNotFound());
        delete(stranger.token(), "/api/rules/" + rule).andExpect(status().isNotFound());
        get(owner.token(), "/api/rules").andExpect(jsonPath("$", hasSize(1)));
    }
}
