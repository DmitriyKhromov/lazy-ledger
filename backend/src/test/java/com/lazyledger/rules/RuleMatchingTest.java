package com.lazyledger.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.lazyledger.IntegrationTestBase;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** RUL-004: применение правил к новым операциям при импорте. */
class RuleMatchingTest extends IntegrationTestBase {

    private UUID onlyTransaction(UUID account, String description) {
        return jdbc.queryForObject("select id from transactions where account_id = ? and description = ?",
                UUID.class, account, description);
    }

    @Test
    @DisplayName("RUL-004: «кофе» не совпадает с «Coffee», срабатывает «star» без учёта регистра")
    void firstMatchingRuleWins() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        UUID coffee = createCategory(user, "Кофе", "EXPENSE");
        UUID fun = createCategory(user, "Развлечения", "EXPENSE");
        createRule(user, "кофе", coffee);
        createRule(user, "star", fun);

        importCsv(user, account, HEADER + "2026-09-10;-100;Coffee STAR\n")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.categorizedByRules").value(1));
        assertThat(categoryOf(onlyTransaction(account, "Coffee STAR"))).isEqualTo(fun);
    }

    @Test
    @DisplayName("RUL-004: правило INCOME не применяется к расходу")
    void typeMismatch() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        UUID salary = createCategory(user, "Зарплата", "INCOME");
        createRule(user, "зарплата", salary);

        importCsv(user, account, HEADER + "2026-09-10;-500;Зарплата за сентябрь\n")
                .andExpect(jsonPath("$.categorizedByRules").value(0));
        assertThat(categoryOf(onlyTransaction(account, "Зарплата за сентябрь"))).isNull();
    }

    @Test
    @DisplayName("RUL-004: несовместимое по типу правило пропускается, применяется следующее")
    void incompatibleRuleSkipped() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        UUID income = createCategory(user, "Возвраты", "INCOME");
        UUID expense = createCategory(user, "Магазины", "EXPENSE");
        createRule(user, "магазин", income);
        createRule(user, "магазин", expense);

        importCsv(user, account, HEADER + "2026-09-10;-300;Магазин у дома\n2026-09-11;300;Магазин возврат\n")
                .andExpect(jsonPath("$.categorizedByRules").value(2));
        assertThat(categoryOf(onlyTransaction(account, "Магазин у дома"))).isEqualTo(expense);
        assertThat(categoryOf(onlyTransaction(account, "Магазин возврат"))).isEqualTo(income);
    }

    @Test
    @DisplayName("RUL-004: подстановочные символы SQL в шаблоне не работают как маски")
    void wildcardsAreLiteral() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        UUID category = createCategory(user, "Скидки", "EXPENSE");
        createRule(user, "100%", category);

        importCsv(user, account, HEADER + "2026-09-10;-1;Скидка 100% бонус\n2026-09-10;-2;Скидка 1000 бонус\n")
                .andExpect(jsonPath("$.categorizedByRules").value(1));
        assertThat(categoryOf(onlyTransaction(account, "Скидка 100% бонус"))).isEqualTo(category);
        assertThat(categoryOf(onlyTransaction(account, "Скидка 1000 бонус"))).isNull();
    }

    @Test
    @DisplayName("RUL-004: правила чужого пользователя не применяются")
    void otherUsersRules() throws Exception {
        var owner = newUser();
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        UUID category = createCategory(owner, "Еда", "EXPENSE");
        createRule(owner, "кофе", category);

        importCsv(user, account, HEADER + "2026-09-10;-100;Кофе\n").andExpect(jsonPath("$.categorizedByRules").value(0));
    }
}
