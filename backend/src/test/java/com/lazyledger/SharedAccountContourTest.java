package com.lazyledger;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SharedAccountContourTest extends IntegrationTestBase {

    @Test
    @DisplayName("AUTH-005: партнёр видит общий счёт и не видит личные данные")
    void partnerSeesSharedNotPersonal() throws Exception {
        TestUser owner = newUser();
        TestUser partner = newUser();
        UUID personal = createAccount(owner, "Карта");
        UUID shared = createSharedAccount(owner, "Семья");
        inviteAndAccept(owner, partner, shared);
        get(partner.token(), "/api/accounts/" + shared).andExpect(status().isOk());
        get(partner.token(), "/api/accounts/" + personal).andExpect(status().isNotFound());
        UUID personalCat = createCategory(owner, "Еда", "EXPENSE");
        UUID personalRule = createRule(owner, "кофе", personalCat);
        UUID personalImp = insertImport(owner, personal, 1);
        UUID personalTx = insertTx(owner, personal, personalImp, "2026-09-10", "-10.00", "Кофе");
        get(partner.token(), "/api/transactions?accountId=" + personal).andExpect(jsonPath("$.totalElements").value(0));
        patch(partner.token(), "/api/transactions/" + personalTx, body("categoryId", personalCat.toString()))
                .andExpect(status().isNotFound());
        get(partner.token(), "/api/imports/" + personalImp).andExpect(status().isNotFound());
        patch(partner.token(), "/api/categories/" + personalCat, body("name", "Продукты"))
                .andExpect(status().isNotFound());
        patch(partner.token(), "/api/rules/" + personalRule, body("pattern", "чай")).andExpect(status().isNotFound());
        get(partner.token(), "/api/budgets/2026-09?accountId=" + personal).andExpect(status().isNotFound());
        get(partner.token(), "/api/reports/monthly?month=2026-09&accountId=" + personal)
                .andExpect(status().isNotFound());
        UUID pending = createSharedAccount(owner, "Дача");
        post(owner.token(), "/api/accounts/" + pending + "/invitations", body("email", partner.email()))
                .andExpect(status().isCreated());
        get(partner.token(), "/api/accounts/" + pending).andExpect(status().isNotFound());
        get(partner.token(), "/api/transactions?accountId=" + pending).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    @DisplayName("CAT-001: категория общего счёта не конфликтует с личной и видна второму владельцу")
    void sharedCategoryContour() throws Exception {
        TestUser owner = newUser();
        TestUser partner = newUser();
        UUID shared = createSharedAccount(owner, "Семья");
        inviteAndAccept(owner, partner, shared);
        createCategory(owner, "Еда", "EXPENSE");
        post(owner.token(), "/api/categories",
                body("name", "Еда", "type", "EXPENSE", "accountId", shared.toString()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accountId").value(shared.toString()));
        post(partner.token(), "/api/categories",
                body("name", "еда", "type", "EXPENSE", "accountId", shared.toString()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CATEGORY_NAME_TAKEN"));
        get(partner.token(), "/api/categories?accountId=" + shared)
                .andExpect(jsonPath("$", hasSize(1)));
        get(owner.token(), "/api/categories").andExpect(jsonPath("$", hasSize(1)));
        post(owner.token(), "/api/categories",
                body("name", "Дом", "type", "EXPENSE", "accountId", shared.toString()))
                .andExpect(status().isCreated());
        get(owner.token(), "/api/categories?accountId=" + shared).andExpect(jsonPath("$", hasSize(2)));
        post(partner.token(), "/api/categories",
                body("name", "Чужая", "type", "EXPENSE", "accountId", createAccount(partner, "Карта").toString()))
                .andExpect(status().isNotFound());
        String sharedCat = read(get(owner.token(), "/api/categories?accountId=" + shared), "$[0].id");
        patch(partner.token(), "/api/categories/" + sharedCat, body("name", "Продукты")).andExpect(status().isOk());
        delete(partner.token(), "/api/categories/" + sharedCat).andExpect(status().isNoContent());
        get(owner.token(), "/api/categories?accountId=" + shared).andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    @DisplayName("IMP-004: повторный импорт вторым владельцем не создаёт дубли")
    void sharedDedup() throws Exception {
        TestUser owner = newUser();
        TestUser partner = newUser();
        UUID shared = createSharedAccount(owner, "Семья");
        inviteAndAccept(owner, partner, shared);
        String csv = HEADER + "2026-09-10;-10.00;Кофе\n";
        importCsv(owner, shared, csv).andExpect(status().isCreated()).andExpect(jsonPath("$.imported").value(1));
        importCsv(partner, shared, csv)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.imported").value(0))
                .andExpect(jsonPath("$.skippedDuplicates").value(1));
        get(partner.token(), "/api/imports")
                .andExpect(jsonPath("$[?(@.importedByEmail=='" + owner.email() + "')]", hasSize(1)));
        java.util.List<String> ownerImports = com.jayway.jsonpath.JsonPath.read(
                text(get(partner.token(), "/api/imports")),
                "$[?(@.importedByEmail=='" + owner.email() + "')].id");
        get(partner.token(), "/api/imports/" + ownerImports.get(0))
                .andExpect(jsonPath("$.fileName").value("statement.csv"))
                .andExpect(jsonPath("$.importedByEmail").value(owner.email()));
        get(partner.token(), "/api/transactions?accountId=" + shared).andExpect(jsonPath("$.totalElements").value(1));
        TestUser stranger = newUser();
        UUID hidden = createSharedAccount(owner, "Дача");
        post(owner.token(), "/api/accounts/" + hidden + "/invitations", body("email", stranger.email()))
                .andExpect(status().isCreated());
        importCsv(stranger, hidden, HEADER + "2026-09-10;-10.00;Кофе\n").andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("TRX-002: категория общего счёта назначается операции этого счёта, личная даёт 404")
    void sharedCategoryAssignment() throws Exception {
        TestUser owner = newUser();
        TestUser partner = newUser();
        UUID shared = createSharedAccount(owner, "Семья");
        inviteAndAccept(owner, partner, shared);
        UUID personalCat = createCategory(owner, "Еда", "EXPENSE");
        UUID sharedCat = UUID.fromString(read(post(owner.token(), "/api/categories",
                body("name", "Еда", "type", "EXPENSE", "accountId", shared.toString())), "$.id"));
        importCsv(owner, shared, HEADER + "2026-09-10;-10.00;Кофе\n").andExpect(status().isCreated());
        String tx = read(get(partner.token(), "/api/transactions?accountId=" + shared), "$.content[0].id");
        patch(partner.token(), "/api/transactions/" + tx, body("categoryId", personalCat.toString()))
                .andExpect(status().isNotFound());
        patch(partner.token(), "/api/transactions/" + tx, body("categoryId", sharedCat.toString()))
                .andExpect(status().isOk());
        get(owner.token(), "/api/transactions?accountId=" + shared)
                .andExpect(jsonPath("$.content[0].categoryId").value(sharedCat.toString()));
        get(partner.token(), "/api/transactions").andExpect(jsonPath("$.totalElements").value(1));
        get(partner.token(), "/api/transactions?categoryId=" + sharedCat)
                .andExpect(jsonPath("$.totalElements").value(1));
        UUID personal = createAccount(owner, "Карта");
        UUID pImp = insertImport(owner, personal, 1);
        UUID pTx = insertTx(owner, personal, pImp, "2026-09-10", "-5.00", "Личное");
        patch(owner.token(), "/api/transactions/" + pTx, body("categoryId", sharedCat.toString()))
                .andExpect(status().isNotFound());
        get(partner.token(), "/api/transactions").andExpect(jsonPath("$..description",
                org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("Личное"))));
    }

    @Test
    @DisplayName("TRF-002: перевод с операцией общего счёта запрещён")
    void sharedTransferForbidden() throws Exception {
        TestUser owner = newUser();
        UUID personal = createAccount(owner, "Карта");
        UUID shared = createSharedAccount(owner, "Семья");
        UUID personalImp = insertImport(owner, personal, 1);
        UUID sharedImp = insertImport(owner, shared, 1);
        UUID outgoing = insertTx(owner, personal, personalImp, "2026-09-10", "-5000.00", "Перевод");
        UUID incoming = insertTx(owner, shared, sharedImp, "2026-09-10", "5000.00", "Поступление");
        post(owner.token(), "/api/transfers",
                body("outgoingTransactionId", outgoing.toString(), "incomingTransactionId", incoming.toString()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_TRANSFER"));
        get(owner.token(), "/api/transfers/suggestions").andExpect(jsonPath("$", hasSize(0)));
        UUID otherShared = createSharedAccount(owner, "Дача");
        UUID otherImp = insertImport(owner, otherShared, 1);
        UUID otherIn = insertTx(owner, otherShared, otherImp, "2026-09-10", "5000.00", "Другое");
        post(owner.token(), "/api/transfers",
                body("outgoingTransactionId", outgoing.toString(), "incomingTransactionId", otherIn.toString()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_TRANSFER"));
    }

    @Test
    @DisplayName("BUD-003: расход общего счёта не входит в личный бюджет и виден в контуре счёта")
    void sharedBudgetSeparated() throws Exception {
        TestUser owner = newUser();
        TestUser partner = newUser();
        UUID shared = createSharedAccount(owner, "Семья");
        inviteAndAccept(owner, partner, shared);
        UUID sharedCat = UUID.fromString(read(post(owner.token(), "/api/categories",
                body("name", "Еда", "type", "EXPENSE", "accountId", shared.toString())), "$.id"));
        put(owner.token(), "/api/budgets/2026-09/" + sharedCat, body("amount", "100.00")).andExpect(status().isOk());
        UUID imp = insertImport(owner, shared, 1);
        UUID tx = insertTx(owner, shared, imp, "2026-09-10", "-40.00", "Кофе");
        jdbc.update("update transactions set category_id = ? where id = ?", sharedCat, tx);
        get(owner.token(), "/api/budgets/2026-09").andExpect(jsonPath("$.items", hasSize(0)));
        get(partner.token(), "/api/budgets/2026-09?accountId=" + shared)
                .andExpect(jsonPath("$.items[0].spent").value("40.00"));
        get(owner.token(), "/api/reports/monthly?month=2026-09").andExpect(jsonPath("$.expense").value("0.00"));
        get(partner.token(), "/api/reports/monthly?month=2026-09&accountId=" + shared)
                .andExpect(jsonPath("$.expense").value("40.00"));
        UUID personalCat = createCategory(owner, "Еда", "EXPENSE");
        put(owner.token(), "/api/budgets/2026-09/" + personalCat, body("amount", "10.00")).andExpect(status().isOk());
        get(owner.token(), "/api/budgets/2026-09").andExpect(jsonPath("$.items", hasSize(1)));
        get(owner.token(), "/api/budgets/2026-09?accountId=" + shared).andExpect(jsonPath("$.items", hasSize(1)));
        UUID personalAccount = createAccount(owner, "Карта");
        get(owner.token(), "/api/reports/monthly?month=2026-09&accountId=" + personalAccount)
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("RUL-004: личное правило не применяется к импорту общего счёта")
    void personalRuleDoesNotApplyToShared() throws Exception {
        TestUser owner = newUser();
        UUID shared = createSharedAccount(owner, "Семья");
        UUID food = createCategory(owner, "Кофе", "EXPENSE");
        createRule(owner, "кофе", food);
        importCsv(owner, shared, HEADER + "2026-09-10;-10.00;Кофе\n")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.categorizedByRules").value(0));
        UUID sharedCat = UUID.fromString(read(post(owner.token(), "/api/categories",
                body("name", "Кофе", "type", "EXPENSE", "accountId", shared.toString())), "$.id"));
        post(owner.token(), "/api/rules",
                body("pattern", "кофе", "categoryId", sharedCat.toString(), "accountId", shared.toString()))
                .andExpect(status().isCreated());
        post(owner.token(), "/api/rules",
                body("pattern", "чай", "categoryId", food.toString(), "accountId", shared.toString()))
                .andExpect(status().isNotFound());
        get(owner.token(), "/api/rules").andExpect(jsonPath("$", hasSize(1)));
        get(owner.token(), "/api/rules?accountId=" + shared).andExpect(jsonPath("$", hasSize(1)));
        TestUser partner = newUser();
        inviteAndAccept(owner, partner, shared);
        importCsv(partner, shared, HEADER + "2026-09-11;-12.00;Кофейня\n")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.categorizedByRules").value(1));
        post(owner.token(), "/api/rules/apply", body()).andExpect(jsonPath("$.categorized").value(0));
        UUID leftoverImp = insertImport(owner, shared, 1);
        insertTx(owner, shared, leftoverImp, "2026-09-12", "-8.00", "Кофе с собой");
        post(owner.token(), "/api/rules/apply", body("accountId", shared.toString()))
                .andExpect(jsonPath("$.categorized").value(2));
    }

    @Test
    @DisplayName("RUL-003: порядок правил общего счёта меняется отдельно от личного контура")
    void sharedRuleOrder() throws Exception {
        TestUser owner = newUser();
        TestUser partner = newUser();
        UUID shared = createSharedAccount(owner, "Семья");
        inviteAndAccept(owner, partner, shared);
        UUID personalCat = createCategory(owner, "Еда", "EXPENSE");
        UUID personalA = createRule(owner, "кофе", personalCat);
        UUID personalB = createRule(owner, "чай", personalCat);
        UUID sharedCat = UUID.fromString(read(post(owner.token(), "/api/categories",
                body("name", "Еда", "type", "EXPENSE", "accountId", shared.toString())), "$.id"));
        UUID a = UUID.fromString(read(post(owner.token(), "/api/rules",
                body("pattern", "кофе", "categoryId", sharedCat.toString(), "accountId", shared.toString())), "$.id"));
        UUID b = UUID.fromString(read(post(owner.token(), "/api/rules",
                body("pattern", "чай", "categoryId", sharedCat.toString(), "accountId", shared.toString())), "$.id"));
        put(partner.token(), "/api/rules/order",
                body("ruleIds", List.of(b.toString(), a.toString()), "accountId", shared.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(b.toString()))
                .andExpect(jsonPath("$[0].position").value(1))
                .andExpect(jsonPath("$[1].id").value(a.toString()));
        get(owner.token(), "/api/rules?accountId=" + shared).andExpect(jsonPath("$[0].id").value(b.toString()));
        get(owner.token(), "/api/rules")
                .andExpect(jsonPath("$[0].id").value(personalA.toString()))
                .andExpect(jsonPath("$[1].id").value(personalB.toString()));
        put(partner.token(), "/api/rules/order", body("ruleIds", List.of(a.toString())))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_RULE_ORDER"));
    }

    @Test
    @DisplayName("BUD-002: удаление бюджета общего счёта не трогает личный бюджет")
    void sharedBudgetDelete() throws Exception {
        TestUser owner = newUser();
        TestUser partner = newUser();
        UUID shared = createSharedAccount(owner, "Семья");
        inviteAndAccept(owner, partner, shared);
        UUID sharedCat = UUID.fromString(read(post(owner.token(), "/api/categories",
                body("name", "Еда", "type", "EXPENSE", "accountId", shared.toString())), "$.id"));
        UUID personalCat = createCategory(owner, "Еда", "EXPENSE");
        put(owner.token(), "/api/budgets/2026-09/" + sharedCat, body("amount", "100.00")).andExpect(status().isOk());
        put(owner.token(), "/api/budgets/2026-10/" + sharedCat, body("amount", "80.00")).andExpect(status().isOk());
        put(owner.token(), "/api/budgets/2026-09/" + personalCat, body("amount", "50.00")).andExpect(status().isOk());
        delete(partner.token(), "/api/budgets/2026-09/" + sharedCat).andExpect(status().isNoContent());
        get(owner.token(), "/api/budgets/2026-09?accountId=" + shared).andExpect(jsonPath("$.items", hasSize(0)));
        get(owner.token(), "/api/budgets/2026-10?accountId=" + shared).andExpect(jsonPath("$.items", hasSize(1)));
        get(owner.token(), "/api/budgets/2026-09").andExpect(jsonPath("$.items", hasSize(1)));
        delete(partner.token(), "/api/budgets/2026-09/" + personalCat).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("REP-002: разбивка отчёта общего счёта не смешивается с личным отчётом")
    void sharedReportBreakdown() throws Exception {
        TestUser owner = newUser();
        TestUser partner = newUser();
        UUID shared = createSharedAccount(owner, "Семья");
        inviteAndAccept(owner, partner, shared);
        UUID sharedCat = UUID.fromString(read(post(owner.token(), "/api/categories",
                body("name", "Еда", "type", "EXPENSE", "accountId", shared.toString())), "$.id"));
        put(owner.token(), "/api/budgets/2026-09/" + sharedCat, body("amount", "100.00")).andExpect(status().isOk());
        UUID imp = insertImport(owner, shared, 2);
        UUID food = insertTx(owner, shared, imp, "2026-09-10", "-40.00", "Кофе");
        insertTx(owner, shared, imp, "2026-09-11", "-10.00", "Такси");
        jdbc.update("update transactions set category_id = ? where id = ?", sharedCat, food);
        UUID personal = createAccount(owner, "Карта");
        UUID personalCat = createCategory(owner, "Еда", "EXPENSE");
        UUID pImp = insertImport(owner, personal, 1);
        UUID pTx = insertTx(owner, personal, pImp, "2026-09-10", "-25.00", "Личное");
        jdbc.update("update transactions set category_id = ? where id = ?", personalCat, pTx);

        get(partner.token(), "/api/reports/monthly?month=2026-09&accountId=" + shared)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expense").value("50.00"))
                .andExpect(jsonPath("$.uncategorizedCount").value(1))
                .andExpect(jsonPath("$.expenseByCategory[0].categoryName").value("Еда"))
                .andExpect(jsonPath("$.expenseByCategory[0].amount").value("40.00"))
                .andExpect(jsonPath("$.expenseByCategory[0].budget").value("100.00"))
                .andExpect(jsonPath("$.expenseByCategory[0].remaining").value("60.00"))
                .andExpect(jsonPath("$.expenseByCategory[1].categoryName").value("Без категории"))
                .andExpect(jsonPath("$.expenseByCategory[1].amount").value("10.00"));
        get(owner.token(), "/api/reports/monthly?month=2026-09")
                .andExpect(jsonPath("$.expense").value("25.00"))
                .andExpect(jsonPath("$.expenseByCategory[0].categoryName").value("Еда"))
                .andExpect(jsonPath("$.expenseByCategory[0].amount").value("25.00"));
    }

    @Test
    @DisplayName("TRX-003: операции личного и общего счёта в одном запросе дают 400")
    void mixedContourBulk() throws Exception {
        TestUser owner = newUser();
        UUID personal = createAccount(owner, "Карта");
        UUID shared = createSharedAccount(owner, "Семья");
        UUID personalCat = createCategory(owner, "Еда", "EXPENSE");
        UUID pImp = insertImport(owner, personal, 1);
        UUID sImp = insertImport(owner, shared, 1);
        UUID pTx = insertTx(owner, personal, pImp, "2026-09-10", "-10.00", "A");
        UUID sTx = insertTx(owner, shared, sImp, "2026-09-10", "-10.00", "B");
        post(owner.token(), "/api/transactions/categorize",
                body("transactionIds", List.of(pTx.toString(), sTx.toString()), "categoryId", personalCat.toString()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }
}
