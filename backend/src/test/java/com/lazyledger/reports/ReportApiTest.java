package com.lazyledger.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.lazyledger.IntegrationTestBase;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ReportApiTest extends IntegrationTestBase {

    private void categorize(TestUser user, UUID tx, UUID category) {
        jdbc.update("update transactions set category_id = ? where id = ?", category, tx);
    }

    /** Сценарий из спецификации: Еда −3000 −2500, Транспорт −500, без категории −180, доход +150000. */
    private record Scenario(TestUser user, UUID account, UUID imp, UUID food, UUID transport, UUID salary) {
    }

    private Scenario scenario() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        UUID imp = insertImport(user, account, 10);
        UUID food = createCategory(user, "Еда", "EXPENSE");
        UUID transport = createCategory(user, "Транспорт", "EXPENSE");
        UUID salary = createCategory(user, "Зарплата", "INCOME");
        categorize(user, insertTx(user, account, imp, "2026-09-03", "-3000", "Магазин"), food);
        categorize(user, insertTx(user, account, imp, "2026-09-18", "-2500", "Рынок"), food);
        categorize(user, insertTx(user, account, imp, "2026-09-12", "-500", "Метро"), transport);
        insertTx(user, account, imp, "2026-09-10", "-180", "Кофе");
        categorize(user, insertTx(user, account, imp, "2026-09-25", "150000", "Зарплата"), salary);
        return new Scenario(user, account, imp, food, transport, salary);
    }

    @Test
    @DisplayName("REP-001: итоги месяца")
    void totals() throws Exception {
        var s = scenario();
        get(s.user().token(), "/api/reports/monthly?month=2026-09").andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2026-09"))
                .andExpect(jsonPath("$.income").value("150000.00"))
                .andExpect(jsonPath("$.expense").value("6180.00"))
                .andExpect(jsonPath("$.net").value("143820.00"))
                .andExpect(jsonPath("$.budgetTotal").value("0.00"))
                .andExpect(jsonPath("$.uncategorizedCount").value(1));
    }

    @Test
    @DisplayName("REP-001: пример из спецификации +150000, −180, −3000, −2500")
    void specExample() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        UUID imp = insertImport(user, account, 4);
        insertTx(user, account, imp, "2026-09-01", "150000", "Зарплата");
        insertTx(user, account, imp, "2026-09-02", "-180", "Кофе");
        insertTx(user, account, imp, "2026-09-03", "-3000", "А");
        insertTx(user, account, imp, "2026-09-04", "-2500", "Б");
        get(user.token(), "/api/reports/monthly?month=2026-09")
                .andExpect(jsonPath("$.income").value("150000.00"))
                .andExpect(jsonPath("$.expense").value("5680.00"))
                .andExpect(jsonPath("$.net").value("144320.00"));
    }

    @Test
    @DisplayName("REP-001: пустой месяц — нули и пустые массивы")
    void emptyMonth() throws Exception {
        var user = newUser();
        get(user.token(), "/api/reports/monthly?month=2026-09").andExpect(status().isOk())
                .andExpect(jsonPath("$.income").value("0.00"))
                .andExpect(jsonPath("$.expense").value("0.00"))
                .andExpect(jsonPath("$.net").value("0.00"))
                .andExpect(jsonPath("$.budgetTotal").value("0.00"))
                .andExpect(jsonPath("$.uncategorizedCount").value(0))
                .andExpect(jsonPath("$.incomeByCategory", hasSize(0)))
                .andExpect(jsonPath("$.expenseByCategory", hasSize(0)));
    }

    @Test
    @DisplayName("REP-001: границы месяца; переводы исключены; несколько счетов суммируются")
    void boundariesTransfersAccounts() throws Exception {
        var user = newUser();
        UUID a = createAccount(user, "Карта");
        UUID b = createAccount(user, "Наличные");
        UUID impA = insertImport(user, a, 5);
        UUID impB = insertImport(user, b, 5);
        insertTx(user, a, impA, "2026-08-31", "-1000", "Август");
        insertTx(user, a, impA, "2026-10-01", "-2000", "Октябрь");
        insertTx(user, a, impA, "2026-09-01", "-10", "Первое");
        insertTx(user, b, impB, "2026-09-30", "-20", "Тридцатое");
        insertTx(user, b, impB, "2026-09-15", "100", "Доход на втором счёте");
        UUID out = insertTx(user, a, impA, "2026-09-10", "-5000", "Перевод");
        UUID in = insertTx(user, b, impB, "2026-09-10", "5000", "Перевод");
        insertTransfer(user, out, in);

        get(user.token(), "/api/reports/monthly?month=2026-09")
                .andExpect(jsonPath("$.income").value("100.00"))
                .andExpect(jsonPath("$.expense").value("30.00"))
                .andExpect(jsonPath("$.net").value("70.00"))
                .andExpect(jsonPath("$.uncategorizedCount").value(3));
    }

    @Test
    @DisplayName("REP-002: порядок, суммы, доли и счётчики разбивки расходов")
    void expenseBreakdown() throws Exception {
        var s = scenario();
        get(s.user().token(), "/api/reports/monthly?month=2026-09")
                .andExpect(jsonPath("$.expenseByCategory", hasSize(3)))
                .andExpect(jsonPath("$.expenseByCategory[0].categoryName").value("Еда"))
                .andExpect(jsonPath("$.expenseByCategory[0].categoryId").value(s.food().toString()))
                .andExpect(jsonPath("$.expenseByCategory[0].amount").value("5500.00"))
                .andExpect(jsonPath("$.expenseByCategory[0].sharePercent").value("89.00"))
                .andExpect(jsonPath("$.expenseByCategory[0].transactionCount").value(2))
                .andExpect(jsonPath("$.expenseByCategory[1].categoryName").value("Транспорт"))
                .andExpect(jsonPath("$.expenseByCategory[1].amount").value("500.00"))
                .andExpect(jsonPath("$.expenseByCategory[1].sharePercent").value("8.09"))
                .andExpect(jsonPath("$.expenseByCategory[2].categoryName").value("Без категории"))
                .andExpect(jsonPath("$.expenseByCategory[2].categoryId").isEmpty())
                .andExpect(jsonPath("$.expenseByCategory[2].amount").value("180.00"))
                .andExpect(jsonPath("$.expenseByCategory[2].sharePercent").value("2.91"))
                .andExpect(jsonPath("$.expenseByCategory[2].transactionCount").value(1));
    }

    @Test
    @DisplayName("REP-002: доходы — «Зарплата» и «Без категории»; только расходы — incomeByCategory пуст")
    void incomeBreakdown() throws Exception {
        var s = scenario();
        insertTx(s.user(), s.account(), s.imp(), "2026-09-26", "1000", "Подарок");
        get(s.user().token(), "/api/reports/monthly?month=2026-09")
                .andExpect(jsonPath("$.incomeByCategory", hasSize(2)))
                .andExpect(jsonPath("$.incomeByCategory[0].categoryName").value("Зарплата"))
                .andExpect(jsonPath("$.incomeByCategory[0].amount").value("150000.00"))
                .andExpect(jsonPath("$.incomeByCategory[1].categoryName").value("Без категории"))
                .andExpect(jsonPath("$.incomeByCategory[1].amount").value("1000.00"))
                .andExpect(jsonPath("$.uncategorizedCount").value(2));

        var only = newUser();
        UUID account = createAccount(only, "Карта");
        insertTx(only, account, insertImport(only, account, 1), "2026-09-01", "-10", "Х");
        get(only.token(), "/api/reports/monthly?month=2026-09").andExpect(jsonPath("$.incomeByCategory", hasSize(0)));
    }

    @Test
    @DisplayName("REP-002: одинаковые суммы — порядок по имени без учёта регистра, «Без категории» последней")
    void tieOrdering() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        UUID imp = insertImport(user, account, 4);
        UUID b = createCategory(user, "бананы", "EXPENSE");
        UUID a = createCategory(user, "Яблоки", "EXPENSE");
        UUID z = createCategory(user, "Арбузы", "EXPENSE");
        categorize(user, insertTx(user, account, imp, "2026-09-01", "-100", "1"), b);
        categorize(user, insertTx(user, account, imp, "2026-09-01", "-100", "2"), a);
        categorize(user, insertTx(user, account, imp, "2026-09-01", "-100", "3"), z);
        insertTx(user, account, imp, "2026-09-01", "-100", "4");

        get(user.token(), "/api/reports/monthly?month=2026-09")
                .andExpect(jsonPath("$.expenseByCategory[0].categoryName").value("Арбузы"))
                .andExpect(jsonPath("$.expenseByCategory[1].categoryName").value("бананы"))
                .andExpect(jsonPath("$.expenseByCategory[2].categoryName").value("Яблоки"))
                .andExpect(jsonPath("$.expenseByCategory[3].categoryName").value("Без категории"));
    }

    @Test
    @DisplayName("REP-003: сравнение с бюджетом")
    void budgetComparison() throws Exception {
        var s = scenario();
        UUID fun = createCategory(s.user(), "Развлечения", "EXPENSE");
        put(s.user().token(), "/api/budgets/2026-09/" + s.food(), body("amount", "10000")).andExpect(status().isOk());
        put(s.user().token(), "/api/budgets/2026-09/" + s.transport(), body("amount", "400")).andExpect(status().isOk());
        put(s.user().token(), "/api/budgets/2026-09/" + fun, body("amount", "2000")).andExpect(status().isOk());

        get(s.user().token(), "/api/reports/monthly?month=2026-09")
                .andExpect(jsonPath("$.budgetTotal").value("12400.00"))
                .andExpect(jsonPath("$.expenseByCategory", hasSize(4)))
                .andExpect(jsonPath("$.expenseByCategory[?(@.categoryName=='Еда')].budget").value("10000.00"))
                .andExpect(jsonPath("$.expenseByCategory[?(@.categoryName=='Еда')].remaining").value("4500.00"))
                .andExpect(jsonPath("$.expenseByCategory[?(@.categoryName=='Еда')].overBudget").value(false))
                .andExpect(jsonPath("$.expenseByCategory[?(@.categoryName=='Транспорт')].remaining").value("-100.00"))
                .andExpect(jsonPath("$.expenseByCategory[?(@.categoryName=='Транспорт')].overBudget").value(true))
                .andExpect(jsonPath("$.expenseByCategory[?(@.categoryName=='Развлечения')].amount").value("0.00"))
                .andExpect(jsonPath("$.expenseByCategory[?(@.categoryName=='Развлечения')].transactionCount").value(0))
                .andExpect(jsonPath("$.expenseByCategory[?(@.categoryName=='Развлечения')].remaining").value("2000.00"))
                .andExpect(jsonPath("$.expenseByCategory[?(@.categoryName=='Развлечения')].sharePercent").value("0.00"))
                .andExpect(jsonPath("$.expenseByCategory[?(@.categoryName=='Без категории')].budget")
                        .value(org.hamcrest.Matchers.contains((Object) null)))
                .andExpect(jsonPath("$.expenseByCategory[?(@.categoryName=='Без категории')].overBudget")
                        .value(false));
    }

    @Test
    @DisplayName("REP-003: категория без бюджета — budget=null, remaining=null, overBudget=false")
    void noBudget() throws Exception {
        var s = scenario();
        JsonNode report = json.readTree(text(get(s.user().token(), "/api/reports/monthly?month=2026-09")));
        JsonNode food = report.get("expenseByCategory").get(0);
        assertThat(food.get("budget").isNull()).isTrue();
        assertThat(food.get("remaining").isNull()).isTrue();
        assertThat(food.get("overBudget").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("REP-003: amount в отчёте равен spent в бюджете; инварианты сумм разбивок")
    void consistency() throws Exception {
        var s = scenario();
        put(s.user().token(), "/api/budgets/2026-09/" + s.food(), body("amount", "10000"));
        put(s.user().token(), "/api/budgets/2026-09/" + s.transport(), body("amount", "400"));

        JsonNode report = json.readTree(text(get(s.user().token(), "/api/reports/monthly?month=2026-09")));
        JsonNode budget = json.readTree(text(get(s.user().token(), "/api/budgets/2026-09")));
        for (JsonNode item : budget.get("items")) {
            for (JsonNode row : report.get("expenseByCategory")) {
                if (!row.get("categoryId").isNull()
                        && row.get("categoryId").asText().equals(item.get("categoryId").asText())) {
                    assertThat(row.get("amount").asText()).isEqualTo(item.get("spent").asText());
                }
            }
        }
        BigDecimal expenseSum = BigDecimal.ZERO;
        for (JsonNode row : report.get("expenseByCategory")) {
            expenseSum = expenseSum.add(new BigDecimal(row.get("amount").asText()));
        }
        BigDecimal incomeSum = BigDecimal.ZERO;
        for (JsonNode row : report.get("incomeByCategory")) {
            incomeSum = incomeSum.add(new BigDecimal(row.get("amount").asText()));
        }
        assertThat(expenseSum).isEqualByComparingTo(report.get("expense").asText());
        assertThat(incomeSum).isEqualByComparingTo(report.get("income").asText());
    }

    @Test
    @DisplayName("REP-004: некорректный или отсутствующий month — 400; без токена — 401")
    void validation() throws Exception {
        var user = newUser();
        for (String query : new String[] {"", "?month=", "?month=2026-9", "?month=2026-13", "?month=2026-00",
                "?month=2026-09-01", "?month=abc"}) {
            get(user.token(), "/api/reports/monthly" + query).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
        get(null, "/api/reports/monthly?month=2026-09").andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("REP-004: данные другого пользователя в отчёт не попадают")
    void isolation() throws Exception {
        var s = scenario();
        var other = newUser();
        UUID otherFood = createCategory(other, "Еда", "EXPENSE");
        put(other.token(), "/api/budgets/2026-09/" + otherFood, body("amount", "777"));
        get(other.token(), "/api/reports/monthly?month=2026-09")
                .andExpect(jsonPath("$.income").value("0.00"))
                .andExpect(jsonPath("$.expense").value("0.00"))
                .andExpect(jsonPath("$.budgetTotal").value("777.00"))
                .andExpect(jsonPath("$.expenseByCategory", hasSize(1)));
        assertThat(s.user().id()).isNotEqualTo(other.id());
    }

    @Test
    @DisplayName("TRF-004: после удаления перевода операции снова учитываются в отчёте")
    void transferDeletionRestoresTotals() throws Exception {
        var user = newUser();
        UUID a = createAccount(user, "Карта");
        UUID b = createAccount(user, "Наличные");
        UUID out = insertTx(user, a, insertImport(user, a, 1), "2026-09-10", "-5000", "Перевод");
        UUID in = insertTx(user, b, insertImport(user, b, 1), "2026-09-10", "5000", "Перевод");
        String transferId = read(post(user.token(), "/api/transfers",
                body("outgoingTransactionId", out, "incomingTransactionId", in)), "$.id");

        get(user.token(), "/api/reports/monthly?month=2026-09").andExpect(jsonPath("$.income").value("0.00"))
                .andExpect(jsonPath("$.expense").value("0.00")).andExpect(jsonPath("$.uncategorizedCount").value(0));
        delete(user.token(), "/api/transfers/" + transferId).andExpect(status().isNoContent());
        get(user.token(), "/api/reports/monthly?month=2026-09").andExpect(jsonPath("$.income").value("5000.00"))
                .andExpect(jsonPath("$.expense").value("5000.00")).andExpect(jsonPath("$.uncategorizedCount").value(2));
    }
}
