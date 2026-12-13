package com.lazyledger.imports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.lazyledger.IntegrationTestBase;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ImportValidationApiTest extends IntegrationTestBase {

    private long importRecords(UUID account) {
        return jdbc.queryForObject("select count(*) from imports where account_id = ?", Long.class, account);
    }

    @Test
    @DisplayName("IMP-002: неверный заголовок")
    void invalidHeader() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        importCsv(user, account, "Date;Amount;Description\n2026-09-10;-1;A\n")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IMPORT_VALIDATION_FAILED"))
                .andExpect(jsonPath("$.totalErrors").value(1))
                .andExpect(jsonPath("$.importErrors", hasSize(1)))
                .andExpect(jsonPath("$.importErrors[0].code").value("INVALID_HEADER"))
                .andExpect(jsonPath("$.importErrors[0].line").value(1));
    }

    @Test
    @DisplayName("IMP-003: три ошибки в разных местах, ничего не записано")
    void atomic() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        String csv = HEADER + "2026-09-10;-1;Ok\n2026-13-01;-10;X\n2026-09-11;-2;Ok2\n2026-09-10;-10,50;X\n"
                + "2026-09-10;0.00;X\n2026-09-12;-3;Ok3\n";
        importCsv(user, account, csv)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IMPORT_VALIDATION_FAILED"))
                .andExpect(jsonPath("$.totalErrors").value(3))
                .andExpect(jsonPath("$.importErrors", hasSize(3)))
                .andExpect(jsonPath("$.importErrors[0].line").value(3))
                .andExpect(jsonPath("$.importErrors[0].code").value("INVALID_DATE"))
                .andExpect(jsonPath("$.importErrors[1].line").value(5))
                .andExpect(jsonPath("$.importErrors[1].code").value("INVALID_AMOUNT"))
                .andExpect(jsonPath("$.importErrors[2].line").value(6))
                .andExpect(jsonPath("$.importErrors[2].code").value("ZERO_AMOUNT"));
        assertThat(countTransactions(account)).isZero();
        assertThat(importRecords(account)).isZero();
    }

    @Test
    @DisplayName("IMP-003: 150 неверных строк — 100 в ответе, totalErrors=150")
    void errorCap() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        String rows = IntStream.range(0, 150).mapToObj(i -> "oops").collect(Collectors.joining("\n"));
        importCsv(user, account, HEADER + rows)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.importErrors", hasSize(100)))
                .andExpect(jsonPath("$.totalErrors").value(150));
    }

    @Test
    @DisplayName("IMP-002: не UTF-8, пустой файл, только заголовок")
    void structural() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        importBytes(user, account, (HEADER + "2026-09-10;-10;Кофе\n").getBytes(java.nio.charset.Charset.forName("windows-1251")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.importErrors[0].code").value("INVALID_ENCODING"));
        importBytes(user, account, new byte[0])
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.importErrors[0].code").value("EMPTY_FILE"));
        importCsv(user, account, HEADER)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.importErrors[0].code").value("EMPTY_FILE"));
        assertThat(importRecords(account)).isZero();
    }

    @Test
    @DisplayName("IMP-002: больше 50 000 строк — единственная ошибка TOO_MANY_ROWS")
    void tooManyRows() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        String rows = IntStream.range(0, 50_001).mapToObj(i -> "2026-09-10;-1;Op" + i).collect(Collectors.joining("\n"));
        importCsv(user, account, HEADER + rows)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.importErrors", hasSize(1)))
                .andExpect(jsonPath("$.importErrors[0].code").value("TOO_MANY_ROWS"));
    }

    @Test
    @DisplayName("IMP-002: файл 5 МБ + 1 байт — 413 FILE_TOO_LARGE, ровно 5 МБ принимается к разбору")
    void tooLarge() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        importBytes(user, account, new byte[5 * 1024 * 1024 + 1])
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.code").value("FILE_TOO_LARGE"));
        importBytes(user, account, new byte[5 * 1024 * 1024])
                .andExpect(status().isBadRequest());
        assertThat(importRecords(account)).isZero();
    }

    @Test
    @DisplayName("IMP-002: BOM и CRLF принимаются; пустые строки пропускаются")
    void bomAndCrlf() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        String csv = "\uFEFFdate;amount;description\r\n2026-09-10;-180.00;Кофе\r\n\r\n2026-09-11;-5;Булка\r\n\r\n";
        importBytes(user, account, csv.getBytes(StandardCharsets.UTF_8))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.imported").value(2));
    }

    @Test
    @DisplayName("IMP-002: описание с точкой с запятой сохраняется целиком")
    void descriptionWithSemicolon() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        importCsv(user, account, HEADER + "2026-09-11;150000.00;Зарплата; сентябрь\n").andExpect(status().isCreated());
        get(user.token(), "/api/transactions").andExpect(jsonPath("$.content[0].description").value("Зарплата; сентябрь"));
    }
}
