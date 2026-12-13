package com.lazyledger.imports;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.lazyledger.IntegrationTestBase;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ImportApiTest extends IntegrationTestBase {

    private static final String THREE = HEADER
            + "2026-09-10;-180.00;Кофе\n2026-09-11;150000.00;Зарплата\n2026-09-12;-50.00;Такси\n";

    @Test
    @DisplayName("IMP-001/IMP-005: загрузка файла создаёт операции и отчёт")
    void importCreatesTransactions() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");

        importCsv(user, account, THREE)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").exists())
                .andExpect(jsonPath("$.accountId").value(account.toString()))
                .andExpect(jsonPath("$.accountName").value("Карта"))
                .andExpect(jsonPath("$.fileName").value("statement.csv"))
                .andExpect(jsonPath("$.createdAt").exists())
                .andExpect(jsonPath("$.periodFrom").value("2026-09-10"))
                .andExpect(jsonPath("$.periodTo").value("2026-09-12"))
                .andExpect(jsonPath("$.totalRows").value(3))
                .andExpect(jsonPath("$.imported").value(3))
                .andExpect(jsonPath("$.skippedDuplicates").value(0))
                .andExpect(jsonPath("$.categorizedByRules").value(0))
                .andExpect(jsonPath("$.unmatchedExisting").value(0));

        get(user.token(), "/api/transactions?accountId=" + account)
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content[0].accountName").value("Карта"))
                .andExpect(jsonPath("$.content[0].amount").value("-50.00"));
    }

    @Test
    @DisplayName("IMP-001: чужой или несуществующий счёт даёт 404 и ничего не создаёт")
    void foreignAccount() throws Exception {
        var owner = newUser();
        var other = newUser();
        UUID account = createAccount(owner, "Карта");

        importCsv(other, account, THREE).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        importCsv(other, UUID.randomUUID(), THREE).andExpect(status().isNotFound());
        org.assertj.core.api.Assertions.assertThat(countTransactions(account)).isZero();
        get(other.token(), "/api/imports").andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    @DisplayName("IMP-001: нет accountId или файла даёт 400 VALIDATION_ERROR")
    void missingParts() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        importCsv(user, null, THREE).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/imports")
                        .param("accountId", account.toString()).header("Authorization", "Bearer " + user.token()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    @DisplayName("IMP-001: без токена 401")
    void unauthenticated() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/imports"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("IMP-005: categorizedByRules считает только созданные операции, совпавшие с правилами")
    void categorizedByRules() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        UUID food = createCategory(user, "Еда", "EXPENSE");
        UUID salary = createCategory(user, "Зарплата", "INCOME");
        createRule(user, "кофе", food);
        createRule(user, "зарплата", salary);

        String csv = HEADER + "2026-09-01;-100;Кофе Старбакс\n2026-09-02;-200;Метро\n2026-09-03;90000;Зарплата\n"
                + "2026-09-04;-10;Кофе\n2026-09-30;-300;Аптека\n";
        importCsv(user, account, csv).andExpect(status().isCreated())
                .andExpect(jsonPath("$.imported").value(5))
                .andExpect(jsonPath("$.categorizedByRules").value(3))
                .andExpect(jsonPath("$.periodFrom").value("2026-09-01"))
                .andExpect(jsonPath("$.periodTo").value("2026-09-30"));
        get(user.token(), "/api/transactions?categoryId=" + food).andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    @DisplayName("IMP-006: история импортов, последний первым; повторный импорт тоже фиксируется")
    void history() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        UUID second = createAccount(user, "Наличные");
        String first = read(importCsv(user, account, THREE), "$.id");
        String repeated = read(importCsv(user, account, THREE), "$.id");
        String other = read(importCsv(user, second, THREE), "$.id");

        get(user.token(), "/api/imports")
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].id").value(other))
                .andExpect(jsonPath("$[1].id").value(repeated))
                .andExpect(jsonPath("$[1].imported").value(0))
                .andExpect(jsonPath("$[2].id").value(first));
        get(user.token(), "/api/imports?accountId=" + account).andExpect(jsonPath("$", hasSize(2)));
        get(user.token(), "/api/imports/" + first).andExpect(status().isOk())
                .andExpect(jsonPath("$.accountName").value("Карта"));
    }

    @Test
    @DisplayName("IMP-006: чужой импорт даёт 404")
    void foreignImport() throws Exception {
        var owner = newUser();
        var other = newUser();
        UUID account = createAccount(owner, "Карта");
        String id = read(importCsv(owner, account, THREE), "$.id");
        get(other.token(), "/api/imports/" + id).andExpect(status().isNotFound());
        get(other.token(), "/api/imports?accountId=" + account).andExpect(jsonPath("$", hasSize(0)));
    }
}
