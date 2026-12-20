package com.lazyledger;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.model.Request;
import com.atlassian.oai.validator.model.SimpleResponse;
import com.atlassian.oai.validator.report.ValidationReport;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Контрактные тесты: ответы бэкенда проверяются по {@code specs/api/openapi.yaml}.
 * Спецификация ищется относительно рабочего каталога бэкенда или задаётся свойством {@code openapi.spec}.
 */
class OpenApiContractTest extends IntegrationTestBase {

    private static OpenApiInteractionValidator validator;

    @BeforeAll
    static void loadSpec() {
        Path spec = Path.of(System.getProperty("openapi.spec", "../specs/api/openapi.yaml")).toAbsolutePath();
        assertThat(spec).as("файл спецификации OpenAPI").exists();
        validator = OpenApiInteractionValidator.createFor(spec.toUri().toString()).build();
    }

    /** Проверяет ответ на соответствие операции из спецификации и возвращает его для дальнейших шагов. */
    private ResultActions conforms(Request.Method method, String path, ResultActions result) throws Exception {
        var response = result.andReturn().getResponse();
        var builder = SimpleResponse.Builder.status(response.getStatus());
        if (response.getContentType() != null) {
            builder.withContentType(response.getContentType());
        }
        String body = response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        if (!body.isEmpty()) {
            builder.withBody(body);
        }
        ValidationReport report = validator.validateResponse(path.split("\\?")[0], method, builder.build());
        assertThat(report.getMessages())
                .as("%s %s -> %d: %s", method, path, response.getStatus(), body)
                .isEmpty();
        return result;
    }

    private static String firstId(String json, String path) {
        List<String> found = com.jayway.jsonpath.JsonPath.read(json, path);
        return found.get(0);
    }

    private ResultActions checkGet(TestUser user, String url) throws Exception {
        return conforms(Request.Method.GET, url, get(user == null ? null : user.token(), url));
    }

    @Test
    @DisplayName("Контракт: auth")
    void auth() throws Exception {
        String email = "contract-" + UUID.randomUUID() + "@example.com";
        conforms(Request.Method.POST, "/api/auth/register",
                post(null, "/api/auth/register", body("email", email, "password", "password1")));
        var login = conforms(Request.Method.POST, "/api/auth/login",
                post(null, "/api/auth/login", body("email", email, "password", "password1")));
        String token = read(login, "$.accessToken");
        conforms(Request.Method.GET, "/api/auth/me", get(token, "/api/auth/me"));
        // ошибки
        conforms(Request.Method.POST, "/api/auth/register",
                post(null, "/api/auth/register", body("email", email, "password", "password1")));
        conforms(Request.Method.POST, "/api/auth/register",
                post(null, "/api/auth/register", body("email", "bad", "password", "x")));
        conforms(Request.Method.POST, "/api/auth/login",
                post(null, "/api/auth/login", body("email", email, "password", "wrong-password")));
        conforms(Request.Method.GET, "/api/auth/me", get(null, "/api/auth/me"));
    }

    @Test
    @DisplayName("Контракт: счета, категории, правила")
    void accountsCategoriesRules() throws Exception {
        var user = newUser();
        String t = user.token();

        var account = conforms(Request.Method.POST, "/api/accounts", post(t, "/api/accounts", body("name", "Карта")));
        String accountId = read(account, "$.id");
        conforms(Request.Method.POST, "/api/accounts", post(t, "/api/accounts", body("name", "карта")));
        conforms(Request.Method.POST, "/api/accounts", post(t, "/api/accounts", body("name", "")));
        checkGet(user, "/api/accounts");
        conforms(Request.Method.PATCH, "/api/accounts/" + accountId,
                patch(t, "/api/accounts/" + accountId, body("name", "Основная")));
        conforms(Request.Method.PATCH, "/api/accounts/" + UUID.randomUUID(),
                patch(t, "/api/accounts/" + UUID.randomUUID(), body("name", "X")));

        var category = conforms(Request.Method.POST, "/api/categories",
                post(t, "/api/categories", body("name", "Еда", "type", "EXPENSE")));
        String categoryId = read(category, "$.id");
        conforms(Request.Method.POST, "/api/categories",
                post(t, "/api/categories", body("name", "еда", "type", "EXPENSE")));
        String second = read(conforms(Request.Method.POST, "/api/categories",
                post(t, "/api/categories", body("name", "Транспорт", "type", "EXPENSE"))), "$.id");
        checkGet(user, "/api/categories");
        conforms(Request.Method.PATCH, "/api/categories/" + categoryId,
                patch(t, "/api/categories/" + categoryId, body("name", "Продукты")));

        var rule = conforms(Request.Method.POST, "/api/rules",
                post(t, "/api/rules", body("pattern", "кофе", "categoryId", categoryId)));
        String ruleId = read(rule, "$.id");
        String ruleTwo = read(conforms(Request.Method.POST, "/api/rules",
                post(t, "/api/rules", body("pattern", "такси", "categoryId", second))), "$.id");
        conforms(Request.Method.POST, "/api/rules", post(t, "/api/rules", body("pattern", "", "categoryId", categoryId)));
        checkGet(user, "/api/rules");
        conforms(Request.Method.PATCH, "/api/rules/" + ruleId,
                patch(t, "/api/rules/" + ruleId, body("pattern", "кофейня")));
        conforms(Request.Method.PUT, "/api/rules/order",
                put(t, "/api/rules/order", body("ruleIds", List.of(ruleTwo, ruleId))));
        conforms(Request.Method.PUT, "/api/rules/order", put(t, "/api/rules/order", body("ruleIds", List.of(ruleId))));
        conforms(Request.Method.POST, "/api/rules/apply", post(t, "/api/rules/apply", body()));
        conforms(Request.Method.DELETE, "/api/rules/" + ruleId, delete(t, "/api/rules/" + ruleId));
        conforms(Request.Method.DELETE, "/api/rules/" + ruleId, delete(t, "/api/rules/" + ruleId));

        conforms(Request.Method.DELETE, "/api/categories/" + second, delete(t, "/api/categories/" + second));
        conforms(Request.Method.DELETE, "/api/accounts/" + accountId, delete(t, "/api/accounts/" + accountId));
        conforms(Request.Method.GET, "/api/accounts", get(null, "/api/accounts"));
    }

    @Test
    @DisplayName("Контракт: импорт, операции, переводы")
    void importTransactionsTransfers() throws Exception {
        var user = newUser();
        String t = user.token();
        UUID card = createAccount(user, "Карта");
        UUID savings = createAccount(user, "Накопительный");
        UUID food = createCategory(user, "Еда", "EXPENSE");
        createRule(user, "кофе", food);

        var imported = conforms(Request.Method.POST, "/api/imports",
                importCsv(user, card, HEADER + "2026-09-10;-180.00;Кофе\n2026-09-11;150000.00;Зарплата\n"
                        + "2026-09-12;-5000.00;Перевод на накопительный\n"));
        String importId = read(imported, "$.id");
        conforms(Request.Method.POST, "/api/imports",
                importCsv(user, card, HEADER + "2026-09-10;-180.00;Кофе\n"));
        conforms(Request.Method.POST, "/api/imports", importCsv(user, card, HEADER + "bad;row;\n"));
        conforms(Request.Method.POST, "/api/imports", importCsv(user, UUID.randomUUID(), HEADER));
        conforms(Request.Method.POST, "/api/imports", importCsv(user, null, HEADER));
        checkGet(user, "/api/imports");
        checkGet(user, "/api/imports?accountId=" + card);
        checkGet(user, "/api/imports/" + importId);
        checkGet(user, "/api/imports/" + UUID.randomUUID());

        UUID incoming = insertTx(user, savings, insertImport(user, savings, 1), "2026-09-12", "5000.00", "Поступление");
        String list = checkGet(user, "/api/transactions?accountId=" + card + "&sort=amount,asc").andReturn().getResponse()
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        checkGet(user, "/api/transactions?uncategorized=true&from=2026-09-01&to=2026-09-30&q=зарплата&size=1&page=1");
        checkGet(user, "/api/transactions?size=0");
        List<String> ids = com.jayway.jsonpath.JsonPath.read(list, "$.content[*].id");
        String coffee = firstId(list, "$.content[?(@.description=='Кофе')].id");
        String outgoing = firstId(list, "$.content[?(@.amount=='-5000.00')].id");
        String salary = firstId(list, "$.content[?(@.amount=='150000.00')].id");
        assertThat(ids).hasSize(3);

        conforms(Request.Method.PATCH, "/api/transactions/" + coffee,
                patch(t, "/api/transactions/" + coffee, body("categoryId", food.toString())));
        conforms(Request.Method.PATCH, "/api/transactions/" + salary,
                patch(t, "/api/transactions/" + salary, body("categoryId", food.toString())));
        conforms(Request.Method.PATCH, "/api/transactions/" + coffee,
                patch(t, "/api/transactions/" + coffee, body("categoryId", null)));
        conforms(Request.Method.POST, "/api/transactions/categorize",
                post(t, "/api/transactions/categorize", body("transactionIds", List.of(coffee), "categoryId", food.toString())));
        conforms(Request.Method.POST, "/api/transactions/categorize",
                post(t, "/api/transactions/categorize", body("transactionIds", List.of(salary), "categoryId", food.toString())));
        conforms(Request.Method.POST, "/api/transactions/categorize",
                post(t, "/api/transactions/categorize", body("transactionIds", List.of(), "categoryId", food.toString())));

        checkGet(user, "/api/transfers/suggestions");
        checkGet(user, "/api/transfers/suggestions?importId=" + importId);
        checkGet(user, "/api/transfers/suggestions?importId=" + UUID.randomUUID());
        checkGet(user, "/api/transfers/suggestions?importId=abc");
        var transfer = conforms(Request.Method.POST, "/api/transfers", post(t, "/api/transfers",
                body("outgoingTransactionId", outgoing, "incomingTransactionId", incoming.toString())));
        String transferId = read(transfer, "$.id");
        conforms(Request.Method.POST, "/api/transfers", post(t, "/api/transfers",
                body("outgoingTransactionId", outgoing, "incomingTransactionId", incoming.toString())));
        conforms(Request.Method.POST, "/api/transfers", post(t, "/api/transfers",
                body("outgoingTransactionId", salary, "incomingTransactionId", salary)));
        checkGet(user, "/api/transfers");
        checkGet(user, "/api/transactions?transfer=ONLY");
        conforms(Request.Method.DELETE, "/api/transfers/" + transferId, delete(t, "/api/transfers/" + transferId));
        conforms(Request.Method.DELETE, "/api/transfers/" + transferId, delete(t, "/api/transfers/" + transferId));
    }

    @Test
    @DisplayName("Контракт: бюджет и отчёт")
    void budgetsAndReports() throws Exception {
        var user = newUser();
        String t = user.token();
        UUID card = createAccount(user, "Карта");
        UUID food = createCategory(user, "Еда", "EXPENSE");
        UUID salary = createCategory(user, "Зарплата", "INCOME");
        UUID importId = insertImport(user, card, 2);
        UUID spent = insertTx(user, card, importId, "2026-09-10", "-5500.00", "Продукты");
        insertTx(user, card, importId, "2026-09-11", "150000.00", "Аванс");
        post(t, "/api/transactions/categorize", body("transactionIds", List.of(spent.toString()), "categoryId", food.toString()));

        conforms(Request.Method.PUT, "/api/budgets/2026-09/" + food,
                put(t, "/api/budgets/2026-09/" + food, body("amount", "10000.00")));
        conforms(Request.Method.PUT, "/api/budgets/2026-09/" + salary,
                put(t, "/api/budgets/2026-09/" + salary, body("amount", "10.00")));
        conforms(Request.Method.PUT, "/api/budgets/2026-09/" + food, put(t, "/api/budgets/2026-09/" + food, body("amount", "0")));
        conforms(Request.Method.PUT, "/api/budgets/2026-09/" + UUID.randomUUID(),
                put(t, "/api/budgets/2026-09/" + UUID.randomUUID(), body("amount", "1.00")));
        checkGet(user, "/api/budgets/2026-09");
        checkGet(user, "/api/budgets/2026-08");
        checkGet(user, "/api/budgets/2026-13");
        checkGet(user, "/api/reports/monthly?month=2026-09");
        checkGet(user, "/api/reports/monthly?month=2026-01");
        checkGet(user, "/api/reports/monthly?month=bad");
        checkGet(null, "/api/reports/monthly?month=2026-09");
        conforms(Request.Method.DELETE, "/api/budgets/2026-09/" + food, delete(t, "/api/budgets/2026-09/" + food));
        conforms(Request.Method.DELETE, "/api/budgets/2026-09/" + food, delete(t, "/api/budgets/2026-09/" + food));
    }

    @Test
    @DisplayName("Контракт: общий счёт, приглашения и журнал")
    void sharedAccountsInvitationsAndLog() throws Exception {
        var owner = newUser();
        var partner = newUser();
        String t = owner.token();
        var shared = conforms(Request.Method.POST, "/api/accounts",
                post(t, "/api/accounts", body("name", "Семья", "kind", "SHARED")));
        String accountId = read(shared, "$.id");
        checkGet(owner, "/api/accounts/" + accountId);
        checkGet(owner, "/api/categories?accountId=" + accountId);
        checkGet(owner, "/api/rules?accountId=" + accountId);
        checkGet(owner, "/api/budgets/2026-09?accountId=" + accountId);
        checkGet(owner, "/api/reports/monthly?month=2026-09&accountId=" + accountId);

        var invitation = conforms(Request.Method.POST, "/api/accounts/" + accountId + "/invitations",
                post(t, "/api/accounts/" + accountId + "/invitations", body("email", partner.email())));
        String invitationId = read(invitation, "$.id");
        checkGet(partner, "/api/invitations");
        conforms(Request.Method.POST, "/api/accounts/" + accountId + "/invitations",
                post(t, "/api/accounts/" + accountId + "/invitations", body("email", "nobody@example.com")));
        conforms(Request.Method.POST, "/api/invitations/" + invitationId + "/accept",
                post(partner.token(), "/api/invitations/" + invitationId + "/accept", body()));
        checkGet(partner, "/api/accounts/" + accountId);
        checkGet(partner, "/api/accounts/" + accountId + "/changes");
        conforms(Request.Method.POST, "/api/accounts/" + accountId + "/changes/read",
                post(partner.token(), "/api/accounts/" + accountId + "/changes/read", body()));
        conforms(Request.Method.POST, "/api/accounts/" + accountId + "/leave",
                post(partner.token(), "/api/accounts/" + accountId + "/leave", body()));
        conforms(Request.Method.POST, "/api/accounts/" + accountId + "/leave",
                post(t, "/api/accounts/" + accountId + "/leave", body()));

        var again = conforms(Request.Method.POST, "/api/accounts/" + accountId + "/invitations",
                post(t, "/api/accounts/" + accountId + "/invitations", body("email", partner.email())));
        String againId = read(again, "$.id");
        conforms(Request.Method.DELETE, "/api/accounts/" + accountId + "/invitations/" + againId,
                delete(t, "/api/accounts/" + accountId + "/invitations/" + againId));
        var third = conforms(Request.Method.POST, "/api/accounts/" + accountId + "/invitations",
                post(t, "/api/accounts/" + accountId + "/invitations", body("email", partner.email())));
        String thirdId = read(third, "$.id");
        conforms(Request.Method.POST, "/api/invitations/" + thirdId + "/decline",
                post(partner.token(), "/api/invitations/" + thirdId + "/decline", body()));
    }
}
