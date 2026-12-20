package com.lazyledger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.containers.PostgreSQLContainer;

/** Общая база интеграционных тестов: один контейнер Postgres на весь прогон. */
@SpringBootTest(properties = "app.jwt.secret=test-secret-test-secret-test-secret-123456")
@AutoConfigureMockMvc
public abstract class IntegrationTestBase {

    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    protected MockMvc mvc;
    @Autowired
    protected JdbcTemplate jdbc;
    @Autowired
    protected ObjectMapper json;

    public record TestUser(UUID id, String email, String token) {
    }

    /** Регистрирует нового пользователя с уникальным email и выполняет вход. */
    protected TestUser newUser() throws Exception {
        String email = "user-" + UUID.randomUUID() + "@example.com";
        String id = read(post(null, "/api/auth/register", body("email", email, "password", "password1")), "$.id");
        String token = read(post(null, "/api/auth/login", body("email", email, "password", "password1")),
                "$.accessToken");
        return new TestUser(UUID.fromString(id), email, token);
    }

    // ---- HTTP-помощники -------------------------------------------------------------------

    protected ResultActions get(String token, String path) throws Exception {
        return mvc.perform(auth(MockMvcRequestBuilders.get(path), token));
    }

    protected ResultActions post(String token, String path, Object body) throws Exception {
        return mvc.perform(auth(MockMvcRequestBuilders.post(path), token).contentType(MediaType.APPLICATION_JSON)
                .content(body instanceof String s ? s : json.writeValueAsString(body)));
    }

    protected ResultActions put(String token, String path, Object body) throws Exception {
        return mvc.perform(auth(MockMvcRequestBuilders.put(path), token).contentType(MediaType.APPLICATION_JSON)
                .content(body instanceof String s ? s : json.writeValueAsString(body)));
    }

    protected ResultActions patch(String token, String path, Object body) throws Exception {
        return mvc.perform(auth(MockMvcRequestBuilders.patch(path), token).contentType(MediaType.APPLICATION_JSON)
                .content(body instanceof String s ? s : json.writeValueAsString(body)));
    }

    protected ResultActions delete(String token, String path) throws Exception {
        return mvc.perform(auth(MockMvcRequestBuilders.delete(path), token));
    }

    private static MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder builder, String token) {
        return token == null ? builder : builder.header("Authorization", "Bearer " + token);
    }

    /** Тело запроса из пар ключ-значение (допускает null). */
    protected static Map<String, Object> body(Object... keyValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put((String) keyValues[i], keyValues[i + 1]);
        }
        return map;
    }

    protected static <T> T read(ResultActions result, String path) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), path);
    }

    protected static String text(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }

    // ---- Сценарии создания данных ----------------------------------------------------------

    protected UUID createAccount(TestUser user, String name) throws Exception {
        return UUID.fromString(read(post(user.token(), "/api/accounts", body("name", name)), "$.id"));
    }

    protected UUID createSharedAccount(TestUser user, String name) throws Exception {
        return UUID.fromString(read(post(user.token(), "/api/accounts", body("name", name, "kind", "SHARED")), "$.id"));
    }

    protected UUID inviteAndAccept(TestUser owner, TestUser invitee, UUID accountId) throws Exception {
        String invitationId = read(post(owner.token(), "/api/accounts/" + accountId + "/invitations",
                body("email", invitee.email())), "$.id");
        post(invitee.token(), "/api/invitations/" + invitationId + "/accept", body()).andReturn();
        return UUID.fromString(invitationId);
    }

    protected UUID createCategory(TestUser user, String name, String type) throws Exception {
        return UUID.fromString(read(post(user.token(), "/api/categories", body("name", name, "type", type)), "$.id"));
    }

    protected UUID createRule(TestUser user, String pattern, UUID categoryId) throws Exception {
        return UUID.fromString(read(post(user.token(), "/api/rules",
                body("pattern", pattern, "categoryId", categoryId.toString())), "$.id"));
    }

    // ---- Импорт ------------------------------------------------------------------------------

    protected ResultActions importCsv(TestUser user, UUID accountId, String content) throws Exception {
        return importBytes(user, accountId, content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    protected ResultActions importBytes(TestUser user, UUID accountId, byte[] content) throws Exception {
        var file = new org.springframework.mock.web.MockMultipartFile("file", "statement.csv", "text/csv", content);
        var request = MockMvcRequestBuilders.multipart("/api/imports").file(file)
                .header("Authorization", "Bearer " + user.token());
        if (accountId != null) {
            request.param("accountId", accountId.toString());
        }
        return mvc.perform(request);
    }

    protected static final String HEADER = "date;amount;description\n";

    protected long countTransactions(UUID accountId) {
        return jdbc.queryForObject("select count(*) from transactions where account_id = ?", Long.class, accountId);
    }

    // ---- Прямая вставка данных ---------------------------------------------------------------

    protected UUID insertImport(TestUser user, UUID accountId, int rows) {
        return jdbc.queryForObject("""
                insert into imports (created_by_user_id, account_id, file_name, period_from, period_to, total_rows, imported,
                                     skipped_duplicates, categorized_by_rules, unmatched_existing)
                values (?, ?, 'test.csv', date '2026-01-01', date '2026-12-31', ?, ?, 0, 0, 0) returning id""",
                UUID.class, user.id(), accountId, rows, rows);
    }

    protected UUID insertTx(TestUser user, UUID accountId, UUID importId, String date, String amount, String description) {
        return jdbc.queryForObject("""
                insert into transactions (account_id, import_id, booked_on, amount, description)
                values (?, ?, ?, ?, ?) returning id""",
                UUID.class, accountId, importId, LocalDate.parse(date), new BigDecimal(amount), description);
    }

    protected UUID insertTransfer(TestUser user, UUID outgoingTx, UUID incomingTx) {
        return jdbc.queryForObject("""
                insert into transfers (user_id, outgoing_transaction_id, incoming_transaction_id)
                values (?, ?, ?) returning id""", UUID.class, user.id(), outgoingTx, incomingTx);
    }

    protected UUID categoryOf(UUID txId) {
        return jdbc.queryForObject("select category_id from transactions where id = ?", UUID.class, txId);
    }
}
