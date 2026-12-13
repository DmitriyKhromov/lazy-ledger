package com.lazyledger.transactions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.lazyledger.IntegrationTestBase;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TransactionCategoryApiTest extends IntegrationTestBase {

    private record Fixture(TestUser user, UUID account, UUID imp) {
    }

    private Fixture fixture() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        return new Fixture(user, account, insertImport(user, account, 10));
    }

    @Test
    @DisplayName("TRX-002: расход + категория EXPENSE — 200, сброс через null")
    void assignAndReset() throws Exception {
        var f = fixture();
        UUID food = createCategory(f.user(), "Еда", "EXPENSE");
        UUID tx = insertTx(f.user(), f.account(), f.imp(), "2026-09-10", "-100", "Кофе");

        patch(f.user().token(), "/api/transactions/" + tx, body("categoryId", food.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categoryId").value(food.toString()))
                .andExpect(jsonPath("$.categoryName").value("Еда"))
                .andExpect(jsonPath("$.amount").value("-100.00"));
        assertThat(categoryOf(tx)).isEqualTo(food);

        patch(f.user().token(), "/api/transactions/" + tx, body("categoryId", null))
                .andExpect(status().isOk()).andExpect(jsonPath("$.categoryId").isEmpty());
        assertThat(categoryOf(tx)).isNull();
    }

    @Test
    @DisplayName("TRX-002: тип категории должен соответствовать знаку суммы")
    void typeMismatch() throws Exception {
        var f = fixture();
        UUID food = createCategory(f.user(), "Еда", "EXPENSE");
        UUID salary = createCategory(f.user(), "Зарплата", "INCOME");
        UUID expense = insertTx(f.user(), f.account(), f.imp(), "2026-09-10", "-100", "Кофе");
        UUID income = insertTx(f.user(), f.account(), f.imp(), "2026-09-10", "100", "Возврат");

        patch(f.user().token(), "/api/transactions/" + expense, body("categoryId", salary.toString()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CATEGORY_TYPE_MISMATCH"));
        patch(f.user().token(), "/api/transactions/" + income, body("categoryId", food.toString()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CATEGORY_TYPE_MISMATCH"));
        patch(f.user().token(), "/api/transactions/" + income, body("categoryId", salary.toString()))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("TRX-002: операции-переводу категорию назначить нельзя, сбросить можно")
    void transfer() throws Exception {
        var f = fixture();
        UUID other = createAccount(f.user(), "Наличные");
        UUID food = createCategory(f.user(), "Еда", "EXPENSE");
        UUID out = insertTx(f.user(), f.account(), f.imp(), "2026-09-10", "-100", "Перевод");
        UUID in = insertTx(f.user(), other, insertImport(f.user(), other, 1), "2026-09-10", "100", "Перевод");
        insertTransfer(f.user(), out, in);

        patch(f.user().token(), "/api/transactions/" + out, body("categoryId", food.toString()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TRANSACTION_IS_TRANSFER"));
        patch(f.user().token(), "/api/transactions/" + out, body("categoryId", null)).andExpect(status().isOk())
                .andExpect(jsonPath("$.transferId").isNotEmpty());
    }

    @Test
    @DisplayName("TRX-002: чужая операция и чужая категория — 404; поле categoryId обязательно")
    void foreignAndValidation() throws Exception {
        var f = fixture();
        var other = newUser();
        UUID food = createCategory(f.user(), "Еда", "EXPENSE");
        UUID foreignFood = createCategory(other, "Еда", "EXPENSE");
        UUID tx = insertTx(f.user(), f.account(), f.imp(), "2026-09-10", "-100", "Кофе");

        patch(other.token(), "/api/transactions/" + tx, body("categoryId", foreignFood.toString()))
                .andExpect(status().isNotFound());
        patch(f.user().token(), "/api/transactions/" + tx, body("categoryId", foreignFood.toString()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        patch(f.user().token(), "/api/transactions/" + UUID.randomUUID(), body("categoryId", food.toString()))
                .andExpect(status().isNotFound());
        patch(f.user().token(), "/api/transactions/" + tx, "{}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        patch(f.user().token(), "/api/transactions/" + tx, body("categoryId", "не-uuid"))
                .andExpect(status().isBadRequest());
        patch(f.user().token(), "/api/transactions/" + tx, body("categoryId", 5)).andExpect(status().isBadRequest());
        assertThat(categoryOf(tx)).isNull();
    }

    @Test
    @DisplayName("TRX-003: массовое назначение трёх расходов")
    void bulk() throws Exception {
        var f = fixture();
        UUID food = createCategory(f.user(), "Еда", "EXPENSE");
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            ids.add(insertTx(f.user(), f.account(), f.imp(), "2026-09-1" + i, "-" + (i + 1), "Op" + i).toString());
        }
        post(f.user().token(), "/api/transactions/categorize", body("transactionIds", ids, "categoryId", food.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.updated").value(3));
        for (String id : ids) {
            assertThat(categoryOf(UUID.fromString(id))).isEqualTo(food);
        }
        post(f.user().token(), "/api/transactions/categorize", body("transactionIds", ids, "categoryId", null))
                .andExpect(status().isOk()).andExpect(jsonPath("$.updated").value(3));
        assertThat(categoryOf(UUID.fromString(ids.get(0)))).isNull();
    }

    @Test
    @DisplayName("TRX-003: атомарность — доход среди расходов, перевод, чужая и несуществующая операции")
    void bulkAtomic() throws Exception {
        var f = fixture();
        var other = newUser();
        UUID otherAccount = createAccount(other, "Чужой");
        UUID food = createCategory(f.user(), "Еда", "EXPENSE");
        UUID a = insertTx(f.user(), f.account(), f.imp(), "2026-09-10", "-1", "A");
        UUID b = insertTx(f.user(), f.account(), f.imp(), "2026-09-10", "-2", "B");
        UUID income = insertTx(f.user(), f.account(), f.imp(), "2026-09-10", "3", "C");
        UUID foreign = insertTx(other, otherAccount, insertImport(other, otherAccount, 1), "2026-09-10", "-4", "D");
        UUID acc2 = createAccount(f.user(), "Вторая");
        UUID counterpart = insertTx(f.user(), acc2, insertImport(f.user(), acc2, 1), "2026-09-10", "1", "T");
        UUID out = insertTx(f.user(), f.account(), f.imp(), "2026-09-10", "-1", "T");
        insertTransfer(f.user(), out, counterpart);

        post(f.user().token(), "/api/transactions/categorize",
                body("transactionIds", List.of(a, b, income), "categoryId", food))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CATEGORY_TYPE_MISMATCH"));
        post(f.user().token(), "/api/transactions/categorize",
                body("transactionIds", List.of(a, b, out), "categoryId", food))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TRANSACTION_IS_TRANSFER"));
        post(f.user().token(), "/api/transactions/categorize",
                body("transactionIds", List.of(a, b, UUID.randomUUID()), "categoryId", food))
                .andExpect(status().isNotFound());
        post(f.user().token(), "/api/transactions/categorize",
                body("transactionIds", List.of(a, b, foreign), "categoryId", food)).andExpect(status().isNotFound());
        assertThat(categoryOf(a)).isNull();
        assertThat(categoryOf(b)).isNull();
        assertThat(categoryOf(foreign)).isNull();
    }

    @Test
    @DisplayName("TRX-003: пусто, больше 500 и дубликаты — 400")
    void bulkValidation() throws Exception {
        var f = fixture();
        UUID food = createCategory(f.user(), "Еда", "EXPENSE");
        UUID a = insertTx(f.user(), f.account(), f.imp(), "2026-09-10", "-1", "A");
        List<UUID> tooMany = new ArrayList<>();
        for (int i = 0; i < 501; i++) {
            tooMany.add(UUID.randomUUID());
        }
        post(f.user().token(), "/api/transactions/categorize", body("transactionIds", List.of(), "categoryId", food))
                .andExpect(status().isBadRequest());
        post(f.user().token(), "/api/transactions/categorize", body("transactionIds", tooMany, "categoryId", food))
                .andExpect(status().isBadRequest());
        post(f.user().token(), "/api/transactions/categorize", body("transactionIds", List.of(a, a), "categoryId", food))
                .andExpect(status().isBadRequest());
        post(f.user().token(), "/api/transactions/categorize", body("categoryId", food))
                .andExpect(status().isBadRequest());
        post(f.user().token(), "/api/transactions/categorize", body("transactionIds", List.of(a)))
                .andExpect(status().isBadRequest());
        assertThat(categoryOf(a)).isNull();
    }
}
