package com.lazyledger;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AccountChangeLogTest extends IntegrationTestBase {

    @Test
    @DisplayName("LOG-001: переименование видно второму владельцу")
    void renameAppearsInFeed() throws Exception {
        TestUser owner = newUser();
        TestUser partner = newUser();
        UUID account = createSharedAccount(owner, "Семья");
        inviteAndAccept(owner, partner, account);
        patch(owner.token(), "/api/accounts/" + account, body("name", "Общее")).andExpect(status().isOk());
        get(partner.token(), "/api/accounts/" + account + "/changes")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].action").value("ACCOUNT_RENAMED"))
                .andExpect(jsonPath("$.content[0].actorEmail").value(owner.email()))
                .andExpect(jsonPath("$.content[0].summary").value("Счёт переименован в «Общее»"));
        get(owner.token(), "/api/accounts/" + account + "/changes")
                .andExpect(jsonPath("$.content[?(@.action=='ACCOUNT_RENAMED')]", hasSize(1)));
        get(newUser().token(), "/api/accounts/" + account + "/changes").andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("LOG-001: журнал личного счёта недоступен")
    void personalHasNoLog() throws Exception {
        TestUser user = newUser();
        UUID account = createAccount(user, "Карта");
        get(user.token(), "/api/accounts/" + account + "/changes").andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("LOG-002: чужое действие увеличивает счётчик, свои нет; открытие ленты снимает счётчик")
    void unreadCount() throws Exception {
        TestUser owner = newUser();
        TestUser partner = newUser();
        UUID account = createSharedAccount(owner, "Семья");
        inviteAndAccept(owner, partner, account);
        post(owner.token(), "/api/accounts/" + account + "/changes/read", body()).andExpect(status().isNoContent());
        post(partner.token(), "/api/accounts/" + account + "/changes/read", body()).andExpect(status().isNoContent());

        post(partner.token(), "/api/categories",
                body("name", "Еда", "type", "EXPENSE", "accountId", account.toString()))
                .andExpect(status().isCreated());
        get(owner.token(), "/api/accounts/" + account).andExpect(jsonPath("$.unreadChangeCount").value(1));
        get(partner.token(), "/api/accounts/" + account).andExpect(jsonPath("$.unreadChangeCount").value(0));

        post(owner.token(), "/api/accounts/" + account + "/changes/read", body()).andExpect(status().isNoContent());
        get(owner.token(), "/api/accounts/" + account).andExpect(jsonPath("$.unreadChangeCount").value(0));

        post(partner.token(), "/api/categories",
                body("name", "Дом", "type", "EXPENSE", "accountId", account.toString()))
                .andExpect(status().isCreated());
        post(partner.token(), "/api/categories",
                body("name", "Дача", "type", "EXPENSE", "accountId", account.toString()))
                .andExpect(status().isCreated());
        get(owner.token(), "/api/accounts/" + account).andExpect(jsonPath("$.unreadChangeCount").value(2));
        post(owner.token(), "/api/accounts/" + account + "/changes/read", body()).andExpect(status().isNoContent());
        get(owner.token(), "/api/accounts/" + account).andExpect(jsonPath("$.unreadChangeCount").value(0));
        UUID personal = createAccount(owner, "Карта");
        post(owner.token(), "/api/accounts/" + personal + "/changes/read", body()).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("LOG-001: новый владелец не видит записи до входа; после выхода журнал недоступен")
    void visibilityAfterJoinAndLeave() throws Exception {
        TestUser owner = newUser();
        TestUser partner = newUser();
        UUID account = createSharedAccount(owner, "Семья");
        patch(owner.token(), "/api/accounts/" + account, body("name", "До входа")).andExpect(status().isOk());
        inviteAndAccept(owner, partner, account);
        get(partner.token(), "/api/accounts/" + account + "/changes")
                .andExpect(jsonPath("$.content[?(@.action=='ACCOUNT_RENAMED')]", hasSize(0)));
        post(partner.token(), "/api/accounts/" + account + "/leave", body()).andExpect(status().isNoContent());
        get(partner.token(), "/api/accounts/" + account + "/changes").andExpect(status().isNotFound());
        get(owner.token(), "/api/accounts/" + account + "/changes")
                .andExpect(jsonPath("$.content[?(@.action=='OWNER_LEFT')]", hasSize(1)));
    }

    @Test
    @DisplayName("LOG-003: массовая смена категории и импорт дают по одной записи")
    void bulkAndImportAreSingleEntries() throws Exception {
        TestUser owner = newUser();
        TestUser partner = newUser();
        UUID account = createSharedAccount(owner, "Семья");
        inviteAndAccept(owner, partner, account);
        UUID food = UUID.fromString(read(post(owner.token(), "/api/categories",
                body("name", "Еда", "type", "EXPENSE", "accountId", account.toString())), "$.id"));
        var imported = importCsv(owner, account, HEADER
                + "2026-09-10;-10.00;A\n2026-09-11;-20.00;B\n2026-09-12;-30.00;C\n")
                .andExpect(status().isCreated());
        String importId = read(imported, "$.id");
        String list = text(get(owner.token(), "/api/transactions?accountId=" + account));
        java.util.List<String> ids = com.jayway.jsonpath.JsonPath.read(list, "$.content[*].id");
        post(owner.token(), "/api/transactions/categorize",
                body("transactionIds", ids, "categoryId", food.toString()))
                .andExpect(status().isOk());
        get(partner.token(), "/api/accounts/" + account + "/changes")
                .andExpect(jsonPath("$.content[?(@.action=='IMPORT_COMPLETED')]", hasSize(1)))
                .andExpect(jsonPath("$.content[?(@.action=='IMPORT_COMPLETED')].importId").value(importId))
                .andExpect(jsonPath("$.content[?(@.action=='TRANSACTION_CATEGORIZED')]", hasSize(1)))
                .andExpect(jsonPath("$.content[?(@.action=='TRANSACTION_CATEGORIZED')].affectedCount").value(3));
        String before = text(get(partner.token(), "/api/accounts/" + account + "/changes"));
        int total = com.jayway.jsonpath.JsonPath.read(before, "$.totalElements");
        importCsv(owner, account, HEADER + "bad;row;\n").andExpect(status().isBadRequest());
        get(partner.token(), "/api/accounts/" + account + "/changes")
                .andExpect(jsonPath("$.totalElements").value(total));
        UUID personal = createAccount(owner, "Карта");
        importCsv(owner, personal, HEADER + "2026-09-10;-10.00;Личное\n").andExpect(status().isCreated());
        get(partner.token(), "/api/accounts/" + account + "/changes")
                .andExpect(jsonPath("$.totalElements").value(total));
    }

    @Test
    @DisplayName("LOG-003: приглашение, категории, правила и бюджет пишут по одной записи")
    void remainingActionsAreLogged() throws Exception {
        TestUser owner = newUser();
        TestUser partner = newUser();
        UUID account = createSharedAccount(owner, "Семья");
        String cancelled = read(post(owner.token(), "/api/accounts/" + account + "/invitations",
                body("email", partner.email())), "$.id");
        delete(owner.token(), "/api/accounts/" + account + "/invitations/" + cancelled)
                .andExpect(status().isNoContent());
        String declined = read(post(owner.token(), "/api/accounts/" + account + "/invitations",
                body("email", partner.email())), "$.id");
        post(partner.token(), "/api/invitations/" + declined + "/decline", body()).andExpect(status().isNoContent());
        inviteAndAccept(owner, partner, account);

        UUID food = UUID.fromString(read(post(partner.token(), "/api/categories",
                body("name", "Еда", "type", "EXPENSE", "accountId", account.toString())), "$.id"));
        patch(partner.token(), "/api/categories/" + food, body("name", "Продукты")).andExpect(status().isOk());
        UUID taxi = UUID.fromString(read(post(partner.token(), "/api/categories",
                body("name", "Такси", "type", "EXPENSE", "accountId", account.toString())), "$.id"));
        UUID coffeeRule = UUID.fromString(read(post(owner.token(), "/api/rules",
                body("pattern", "кофе", "categoryId", food.toString(), "accountId", account.toString())), "$.id"));
        UUID teaRule = UUID.fromString(read(post(owner.token(), "/api/rules",
                body("pattern", "чай", "categoryId", food.toString(), "accountId", account.toString())), "$.id"));
        patch(owner.token(), "/api/rules/" + coffeeRule, body("pattern", "латте")).andExpect(status().isOk());
        put(owner.token(), "/api/rules/order",
                body("ruleIds", List.of(teaRule.toString(), coffeeRule.toString()), "accountId", account.toString()))
                .andExpect(status().isOk());
        UUID imp = insertImport(owner, account, 1);
        insertTx(owner, account, imp, "2026-09-10", "-10.00", "Чай");
        post(owner.token(), "/api/rules/apply", body("accountId", account.toString()))
                .andExpect(jsonPath("$.categorized").value(1));
        delete(owner.token(), "/api/rules/" + coffeeRule).andExpect(status().isNoContent());
        put(partner.token(), "/api/budgets/2026-09/" + food, body("amount", "100.00")).andExpect(status().isOk());
        delete(partner.token(), "/api/budgets/2026-09/" + food).andExpect(status().isNoContent());
        delete(partner.token(), "/api/categories/" + taxi).andExpect(status().isNoContent());
        post(partner.token(), "/api/accounts/" + account + "/leave", body()).andExpect(status().isNoContent());

        String feed = text(get(owner.token(), "/api/accounts/" + account + "/changes?size=50"));
        java.util.List<String> actions = com.jayway.jsonpath.JsonPath.read(feed, "$.content[*].action");
        org.assertj.core.api.Assertions.assertThat(actions).contains(
                "INVITATION_CREATED",
                "INVITATION_CANCELLED",
                "INVITATION_DECLINED",
                "OWNER_JOINED",
                "CATEGORY_CREATED",
                "CATEGORY_RENAMED",
                "CATEGORY_DELETED",
                "RULE_CREATED",
                "RULE_UPDATED",
                "RULES_REORDERED",
                "RULES_APPLIED",
                "RULE_DELETED",
                "BUDGET_SET",
                "BUDGET_DELETED",
                "OWNER_LEFT");
        org.assertj.core.api.Assertions.assertThat(actions.stream().filter("INVITATION_CREATED"::equals).count())
                .isEqualTo(3);
        org.assertj.core.api.Assertions.assertThat(actions.stream().filter("CATEGORY_CREATED"::equals).count())
                .isEqualTo(2);
        org.assertj.core.api.Assertions.assertThat(actions.stream().filter("RULE_CREATED"::equals).count())
                .isEqualTo(2);
    }
}
