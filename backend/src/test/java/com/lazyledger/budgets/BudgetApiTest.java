package com.lazyledger.budgets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.lazyledger.IntegrationTestBase;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class BudgetApiTest extends IntegrationTestBase {

    private long budgetRows(TestUser user) {
        return jdbc.queryForObject("select count(*) from budgets where user_id = ?", Long.class, user.id());
    }

    @Test
    @DisplayName("BUD-001: создание и замена бюджета — всегда одна строка")
    void createAndReplace() throws Exception {
        var user = newUser();
        UUID food = createCategory(user, "Еда", "EXPENSE");

        put(user.token(), "/api/budgets/2026-09/" + food, body("amount", "15000.00"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categoryId").value(food.toString()))
                .andExpect(jsonPath("$.categoryName").value("Еда"))
                .andExpect(jsonPath("$.amount").value("15000.00"))
                .andExpect(jsonPath("$.spent").value("0.00"))
                .andExpect(jsonPath("$.remaining").value("15000.00"))
                .andExpect(jsonPath("$.usedPercent").value("0.00"))
                .andExpect(jsonPath("$.overBudget").value(false));
        assertThat(budgetRows(user)).isEqualTo(1);

        put(user.token(), "/api/budgets/2026-09/" + food, body("amount", "20000")).andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").value("20000.00"));
        assertThat(budgetRows(user)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select amount from budgets where user_id = ?", java.math.BigDecimal.class,
                user.id())).isEqualByComparingTo("20000");
        get(user.token(), "/api/budgets/2026-09").andExpect(jsonPath("$.items", hasSize(1)));
    }

    @Test
    @DisplayName("BUD-001: числовое значение amount в JSON тоже принимается")
    void numericAmount() throws Exception {
        var user = newUser();
        UUID food = createCategory(user, "Еда", "EXPENSE");
        put(user.token(), "/api/budgets/2026-09/" + food, "{\"amount\": 1500.5}").andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").value("1500.50"));
    }

    @Test
    @DisplayName("BUD-001: категория дохода — 409 BUDGET_CATEGORY_NOT_EXPENSE")
    void incomeCategory() throws Exception {
        var user = newUser();
        UUID salary = createCategory(user, "Зарплата", "INCOME");
        put(user.token(), "/api/budgets/2026-09/" + salary, body("amount", "100"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BUDGET_CATEGORY_NOT_EXPENSE"));
        assertThat(budgetRows(user)).isZero();
    }

    @Test
    @DisplayName("BUD-001: нулевая, отрицательная, с тремя знаками, пустая и нечисловая сумма — 400")
    void invalidAmount() throws Exception {
        var user = newUser();
        UUID food = createCategory(user, "Еда", "EXPENSE");
        for (Object amount : new Object[] {"0", "0.00", "-5", "10.555", "abc", "", "1 000", "10,5",
                "1000000000000", null}) {
            put(user.token(), "/api/budgets/2026-09/" + food, body("amount", amount))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
        put(user.token(), "/api/budgets/2026-09/" + food, "{}").andExpect(status().isBadRequest());
        put(user.token(), "/api/budgets/2026-09/" + food, body("amount", "999999999999.99"))
                .andExpect(status().isOk());
        assertThat(budgetRows(user)).isEqualTo(1);
    }

    @Test
    @DisplayName("BUD-001: некорректный месяц — 400, чужая и несуществующая категория — 404")
    void invalidMonthAndForeignCategory() throws Exception {
        var user = newUser();
        var other = newUser();
        UUID food = createCategory(user, "Еда", "EXPENSE");
        UUID foreign = createCategory(other, "Еда", "EXPENSE");
        for (String month : new String[] {"2026-13", "2026-9", "2026-00", "202609", "abc", "2026-09-01"}) {
            put(user.token(), "/api/budgets/" + month + "/" + food, body("amount", "100"))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
            get(user.token(), "/api/budgets/" + month).andExpect(status().isBadRequest());
            delete(user.token(), "/api/budgets/" + month + "/" + food).andExpect(status().isBadRequest());
        }
        put(user.token(), "/api/budgets/2026-09/" + foreign, body("amount", "100")).andExpect(status().isNotFound());
        put(user.token(), "/api/budgets/2026-09/" + UUID.randomUUID(), body("amount", "100"))
                .andExpect(status().isNotFound());
        assertThat(budgetRows(user) + budgetRows(other)).isZero();
    }

    @Test
    @DisplayName("BUD-002: удаление за сентябрь не трогает октябрь; повторное удаление — 404")
    void delete() throws Exception {
        var user = newUser();
        var other = newUser();
        UUID food = createCategory(user, "Еда", "EXPENSE");
        put(user.token(), "/api/budgets/2026-09/" + food, body("amount", "100")).andExpect(status().isOk());
        put(user.token(), "/api/budgets/2026-10/" + food, body("amount", "200")).andExpect(status().isOk());

        delete(other.token(), "/api/budgets/2026-09/" + food).andExpect(status().isNotFound());
        delete(user.token(), "/api/budgets/2026-09/" + food).andExpect(status().isNoContent());
        delete(user.token(), "/api/budgets/2026-09/" + food).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        get(user.token(), "/api/budgets/2026-09").andExpect(jsonPath("$.items", hasSize(0)));
        get(user.token(), "/api/budgets/2026-10").andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].amount").value("200.00"));
    }

    @Test
    @DisplayName("BUD-003: факт расходов, остаток и процент")
    void spent() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        UUID imp = insertImport(user, account, 5);
        UUID food = createCategory(user, "Еда", "EXPENSE");
        UUID tx1 = insertTx(user, account, imp, "2026-09-05", "-3000", "Магазин");
        UUID tx2 = insertTx(user, account, imp, "2026-09-20", "-2500", "Рынок");
        patch(user.token(), "/api/transactions/" + tx1, body("categoryId", food)).andExpect(status().isOk());
        patch(user.token(), "/api/transactions/" + tx2, body("categoryId", food)).andExpect(status().isOk());
        put(user.token(), "/api/budgets/2026-09/" + food, body("amount", "10000")).andExpect(status().isOk());

        get(user.token(), "/api/budgets/2026-09").andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2026-09"))
                .andExpect(jsonPath("$.items[0].categoryName").value("Еда"))
                .andExpect(jsonPath("$.items[0].amount").value("10000.00"))
                .andExpect(jsonPath("$.items[0].spent").value("5500.00"))
                .andExpect(jsonPath("$.items[0].remaining").value("4500.00"))
                .andExpect(jsonPath("$.items[0].usedPercent").value("55.00"))
                .andExpect(jsonPath("$.items[0].overBudget").value(false))
                .andExpect(jsonPath("$.totals.budget").value("10000.00"))
                .andExpect(jsonPath("$.totals.spent").value("5500.00"))
                .andExpect(jsonPath("$.totals.remaining").value("4500.00"));
    }

    @Test
    @DisplayName("BUD-003: перерасход — отрицательный остаток, процент больше 100")
    void overBudget() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        UUID food = createCategory(user, "Еда", "EXPENSE");
        UUID tx = insertTx(user, account, insertImport(user, account, 1), "2026-09-05", "-12000", "Магазин");
        patch(user.token(), "/api/transactions/" + tx, body("categoryId", food));
        put(user.token(), "/api/budgets/2026-09/" + food, body("amount", "10000"));

        get(user.token(), "/api/budgets/2026-09")
                .andExpect(jsonPath("$.items[0].remaining").value("-2000.00"))
                .andExpect(jsonPath("$.items[0].usedPercent").value("120.00"))
                .andExpect(jsonPath("$.items[0].overBudget").value(true))
                .andExpect(jsonPath("$.totals.remaining").value("-2000.00"));
    }

    @Test
    @DisplayName("BUD-003: границы месяца, переводы, доходы и другие месяцы не входят в факт")
    void boundaries() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        UUID account2 = createAccount(user, "Наличные");
        UUID imp = insertImport(user, account, 6);
        UUID imp2 = insertImport(user, account2, 1);
        UUID food = createCategory(user, "Еда", "EXPENSE");
        UUID sep30 = insertTx(user, account, imp, "2026-09-30", "-100", "A");
        UUID oct1 = insertTx(user, account, imp, "2026-10-01", "-200", "B");
        UUID aug31 = insertTx(user, account, imp, "2026-08-31", "-400", "C");
        UUID sep1 = insertTx(user, account, imp, "2026-09-01", "-1", "D");
        UUID transferOut = insertTx(user, account, imp, "2026-09-10", "-5000", "Перевод");
        UUID transferIn = insertTx(user, account2, imp2, "2026-09-10", "5000", "Перевод");
        for (UUID tx : new UUID[] {sep30, oct1, aug31, sep1, transferOut}) {
            jdbc.update("update transactions set category_id = ? where id = ?", food, tx);
        }
        insertTransfer(user, transferOut, transferIn);
        put(user.token(), "/api/budgets/2026-09/" + food, body("amount", "1000"));

        get(user.token(), "/api/budgets/2026-09").andExpect(jsonPath("$.items[0].spent").value("101.00"));
        get(user.token(), "/api/budgets/2026-10").andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    @DisplayName("BUD-003: расходы без бюджета не входят в totals; пустой месяц — нули; другой месяц — пусто")
    void totalsAndEmpty() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        UUID food = createCategory(user, "Еда", "EXPENSE");
        UUID transport = createCategory(user, "Транспорт", "EXPENSE");
        UUID tx = insertTx(user, account, insertImport(user, account, 1), "2026-09-05", "-1000", "Метро");
        patch(user.token(), "/api/transactions/" + tx, body("categoryId", transport));
        put(user.token(), "/api/budgets/2026-09/" + food, body("amount", "100"));

        get(user.token(), "/api/budgets/2026-09").andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.totals.spent").value("0.00"))
                .andExpect(jsonPath("$.totals.budget").value("100.00"));
        get(user.token(), "/api/budgets/2026-08").andExpect(jsonPath("$.items", hasSize(0)))
                .andExpect(jsonPath("$.totals.budget").value("0.00"))
                .andExpect(jsonPath("$.totals.spent").value("0.00"))
                .andExpect(jsonPath("$.totals.remaining").value("0.00"));
    }

    @Test
    @DisplayName("BUD-003: сортировка по имени без учёта регистра; данные другого пользователя не видны")
    void sortingAndIsolation() throws Exception {
        var user = newUser();
        var other = newUser();
        UUID b = createCategory(user, "бензин", "EXPENSE");
        UUID a = createCategory(user, "Аптека", "EXPENSE");
        UUID c = createCategory(user, "Еда", "EXPENSE");
        put(user.token(), "/api/budgets/2026-09/" + c, body("amount", "1"));
        put(user.token(), "/api/budgets/2026-09/" + b, body("amount", "2"));
        put(user.token(), "/api/budgets/2026-09/" + a, body("amount", "3"));

        get(user.token(), "/api/budgets/2026-09")
                .andExpect(jsonPath("$.items[0].categoryName").value("Аптека"))
                .andExpect(jsonPath("$.items[1].categoryName").value("бензин"))
                .andExpect(jsonPath("$.items[2].categoryName").value("Еда"))
                .andExpect(jsonPath("$.totals.budget").value("6.00"));
        get(other.token(), "/api/budgets/2026-09").andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    @DisplayName("CAT-004: удаление категории удаляет её бюджеты")
    void categoryDeleteCascades() throws Exception {
        var user = newUser();
        UUID food = createCategory(user, "Еда", "EXPENSE");
        put(user.token(), "/api/budgets/2026-09/" + food, body("amount", "100"));
        delete(user.token(), "/api/categories/" + food).andExpect(status().isNoContent());
        assertThat(budgetRows(user)).isZero();
    }

    @Test
    @DisplayName("BUD: без токена 401")
    void unauthenticated() throws Exception {
        get(null, "/api/budgets/2026-09").andExpect(status().isUnauthorized());
        put(null, "/api/budgets/2026-09/" + UUID.randomUUID(), body("amount", "1")).andExpect(status().isUnauthorized());
    }
}
