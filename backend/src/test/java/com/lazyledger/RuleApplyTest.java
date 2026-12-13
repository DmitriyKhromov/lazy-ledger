package com.lazyledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class RuleApplyTest extends IntegrationTestBase {

    @Test
    @DisplayName("RUL-005: применяются только совпавшие правила, остальные операции остаются без категории")
    void appliesMatchingRulesOnly() throws Exception {
        TestUser user = newUser();
        UUID account = createAccount(user, "Счёт");
        UUID imp = insertImport(user, account, 10);
        UUID coffee = createCategory(user, "Кофе", "EXPENSE");
        createRule(user, "кофе", coffee);

        UUID[] matching = new UUID[4];
        for (int i = 0; i < 4; i++) {
            matching[i] = insertTx(user, account, imp, "2026-09-0" + (i + 1), "-100.00", "Кофе в " + i);
        }
        UUID[] other = new UUID[6];
        for (int i = 0; i < 6; i++) {
            other[i] = insertTx(user, account, imp, "2026-09-1" + i, "-50.00", "Прочее " + i);
        }

        post(user.token(), "/api/rules/apply", "{}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.categorized").value(4));

        for (UUID id : matching) {
            assertThat(categoryOf(id)).isEqualTo(coffee);
        }
        for (UUID id : other) {
            assertThat(categoryOf(id)).isNull();
        }
        post(user.token(), "/api/rules/apply", "{}").andExpect(jsonPath("$.categorized").value(0));
    }

    @Test
    @DisplayName("RUL-004/RUL-005: сопоставление без учёта регистра по подстроке, в том числе кириллицы")
    void caseInsensitiveSubstring() throws Exception {
        TestUser user = newUser();
        UUID account = createAccount(user, "Счёт");
        UUID imp = insertImport(user, account, 2);
        UUID coffee = createCategory(user, "Кофе", "EXPENSE");
        createRule(user, "кофе", coffee);
        UUID upper = insertTx(user, account, imp, "2026-09-01", "-100.00", "КОФЕ-хаус на углу");
        UUID latin = insertTx(user, account, imp, "2026-09-02", "-100.00", "Coffee shop");

        post(user.token(), "/api/rules/apply", "{}").andExpect(jsonPath("$.categorized").value(1));

        assertThat(categoryOf(upper)).isEqualTo(coffee);
        assertThat(categoryOf(latin)).isNull();
    }

    @Test
    @DisplayName("RUL-004: операция получает категорию первого по приоритету правила")
    void firstRuleByPriorityWins() throws Exception {
        TestUser user = newUser();
        UUID account = createAccount(user, "Счёт");
        UUID imp = insertImport(user, account, 1);
        UUID coffee = createCategory(user, "Кофе", "EXPENSE");
        UUID fun = createCategory(user, "Развлечения", "EXPENSE");
        createRule(user, "star", fun);
        createRule(user, "star", coffee);
        UUID tx = insertTx(user, account, imp, "2026-09-01", "-100.00", "Coffee STAR");

        post(user.token(), "/api/rules/apply", "{}").andExpect(jsonPath("$.categorized").value(1));

        assertThat(categoryOf(tx)).isEqualTo(fun);
    }

    @Test
    @DisplayName("RUL-004: правило с несовместимым типом пропускается, срабатывает следующее совместимое")
    void typeMismatchSkipsRule() throws Exception {
        TestUser user = newUser();
        UUID account = createAccount(user, "Счёт");
        UUID imp = insertImport(user, account, 2);
        UUID salary = createCategory(user, "Зарплата", "INCOME");
        UUID bonusExpense = createCategory(user, "Прочие расходы", "EXPENSE");
        createRule(user, "зарплата", salary);
        createRule(user, "зарплата", bonusExpense);
        UUID income = insertTx(user, account, imp, "2026-09-01", "500.00", "Зарплата за сентябрь");
        UUID expense = insertTx(user, account, imp, "2026-09-02", "-500.00", "Зарплата возврат");

        post(user.token(), "/api/rules/apply", "{}").andExpect(jsonPath("$.categorized").value(2));

        assertThat(categoryOf(income)).isEqualTo(salary);
        assertThat(categoryOf(expense)).isEqualTo(bonusExpense);
    }

    @Test
    @DisplayName("RUL-004: расход не получает категорию дохода, если подходящего правила нет")
    void expenseNotCategorizedByIncomeRule() throws Exception {
        TestUser user = newUser();
        UUID account = createAccount(user, "Счёт");
        UUID imp = insertImport(user, account, 1);
        UUID salary = createCategory(user, "Зарплата", "INCOME");
        createRule(user, "зарплата", salary);
        UUID expense = insertTx(user, account, imp, "2026-09-01", "-500.00", "Зарплата за сентябрь");

        post(user.token(), "/api/rules/apply", "{}").andExpect(jsonPath("$.categorized").value(0));

        assertThat(categoryOf(expense)).isNull();
    }

    @Test
    @DisplayName("RUL-005: вручную назначенная категория не перезаписывается")
    void manualCategoryKept() throws Exception {
        TestUser user = newUser();
        UUID account = createAccount(user, "Счёт");
        UUID imp = insertImport(user, account, 1);
        UUID coffee = createCategory(user, "Кофе", "EXPENSE");
        UUID fun = createCategory(user, "Развлечения", "EXPENSE");
        createRule(user, "кофе", coffee);
        UUID tx = insertTx(user, account, imp, "2026-09-01", "-100.00", "Кофе");
        jdbc.update("update transactions set category_id = ? where id = ?", fun, tx);

        post(user.token(), "/api/rules/apply", "{}").andExpect(jsonPath("$.categorized").value(0));

        assertThat(categoryOf(tx)).isEqualTo(fun);
    }

    @Test
    @DisplayName("RUL-005: операции-переводы не изменяются")
    void transfersUntouched() throws Exception {
        TestUser user = newUser();
        UUID account1 = createAccount(user, "Счёт 1");
        UUID account2 = createAccount(user, "Счёт 2");
        UUID imp1 = insertImport(user, account1, 1);
        UUID imp2 = insertImport(user, account2, 1);
        UUID transferCategory = createCategory(user, "Прочее", "EXPENSE");
        createRule(user, "перевод", transferCategory);
        UUID outgoing = insertTx(user, account1, imp1, "2026-09-10", "-5000.00", "Перевод себе");
        UUID incoming = insertTx(user, account2, imp2, "2026-09-10", "5000.00", "Перевод себе");
        insertTransfer(user, outgoing, incoming);

        post(user.token(), "/api/rules/apply", "{}").andExpect(jsonPath("$.categorized").value(0));

        assertThat(categoryOf(outgoing)).isNull();
        assertThat(categoryOf(incoming)).isNull();
    }

    @Test
    @DisplayName("RUL-005: подстановочные символы LIKE в pattern трактуются буквально")
    void likeWildcardsEscaped() throws Exception {
        TestUser user = newUser();
        UUID account = createAccount(user, "Счёт");
        UUID imp = insertImport(user, account, 2);
        UUID discount = createCategory(user, "Скидки", "EXPENSE");
        createRule(user, "100%", discount);
        UUID literal = insertTx(user, account, imp, "2026-09-01", "-10.00", "Скидка 100% на всё");
        UUID wildcardBait = insertTx(user, account, imp, "2026-09-02", "-10.00", "Цена 1000 рублей");

        post(user.token(), "/api/rules/apply", "{}").andExpect(jsonPath("$.categorized").value(1));

        assertThat(categoryOf(literal)).isEqualTo(discount);
        assertThat(categoryOf(wildcardBait)).isNull();
    }

    @Test
    @DisplayName("RUL-005: accountId ограничивает применение одним счётом")
    void limitedToAccount() throws Exception {
        TestUser user = newUser();
        UUID account1 = createAccount(user, "Счёт 1");
        UUID account2 = createAccount(user, "Счёт 2");
        UUID imp1 = insertImport(user, account1, 1);
        UUID imp2 = insertImport(user, account2, 1);
        UUID coffee = createCategory(user, "Кофе", "EXPENSE");
        createRule(user, "кофе", coffee);
        UUID tx1 = insertTx(user, account1, imp1, "2026-09-01", "-100.00", "Кофе");
        UUID tx2 = insertTx(user, account2, imp2, "2026-09-01", "-100.00", "Кофе");

        post(user.token(), "/api/rules/apply", body("accountId", account1.toString()))
                .andExpect(jsonPath("$.categorized").value(1));

        assertThat(categoryOf(tx1)).isEqualTo(coffee);
        assertThat(categoryOf(tx2)).isNull();
    }

    @Test
    @DisplayName("RUL-005: чужой счёт даёт 404; без счетов и правил результат 0")
    void foreignAccountAndEmpty() throws Exception {
        TestUser user = newUser();
        post(user.token(), "/api/rules/apply", body("accountId", UUID.randomUUID().toString()))
                .andExpect(status().isNotFound());
        post(user.token(), "/api/rules/apply", "")
                .andExpect(status().isOk()).andExpect(jsonPath("$.categorized").value(0));
    }

    @Test
    @DisplayName("RUL-005: операции других пользователей не затрагиваются")
    void otherUsersUntouched() throws Exception {
        TestUser user = newUser();
        TestUser stranger = newUser();
        UUID strangerAccount = createAccount(stranger, "Счёт");
        UUID imp = insertImport(stranger, strangerAccount, 1);
        UUID strangerTx = insertTx(stranger, strangerAccount, imp, "2026-09-01", "-100.00", "Кофе");
        createRule(user, "кофе", createCategory(user, "Кофе", "EXPENSE"));

        post(user.token(), "/api/rules/apply", "{}").andExpect(jsonPath("$.categorized").value(0));

        assertThat(categoryOf(strangerTx)).isNull();
    }
}
