package com.lazyledger.imports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.lazyledger.IntegrationTestBase;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ImportDedupTest extends IntegrationTestBase {

    private static final String COFFEE = "2026-09-10;-180.00;Кофе\n";

    private static String repeat(String row, int times) {
        return HEADER + row.repeat(times);
    }

    @Test
    @DisplayName("IMP-004: две одинаковые строки в первом файле дают две операции, повтор файла ничего не создаёт")
    void sameRowsAndReupload() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        importCsv(user, account, repeat(COFFEE, 2)).andExpect(jsonPath("$.imported").value(2))
                .andExpect(jsonPath("$.skippedDuplicates").value(0));
        importCsv(user, account, repeat(COFFEE, 2)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.imported").value(0))
                .andExpect(jsonPath("$.skippedDuplicates").value(2))
                .andExpect(jsonPath("$.totalRows").value(2))
                .andExpect(jsonPath("$.unmatchedExisting").value(0));
        assertThat(countTransactions(account)).isEqualTo(2);
    }

    @Test
    @DisplayName("IMP-004: в БД одна, в файле три — создаются две")
    void moreInFileThanInDb() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        importCsv(user, account, repeat(COFFEE, 1)).andExpect(jsonPath("$.imported").value(1));
        importCsv(user, account, repeat(COFFEE, 3))
                .andExpect(jsonPath("$.imported").value(2))
                .andExpect(jsonPath("$.skippedDuplicates").value(1));
        assertThat(countTransactions(account)).isEqualTo(3);
    }

    @Test
    @DisplayName("IMP-004: в БД две, в файле одна — ничего не создаётся, unmatchedExisting=1")
    void moreInDbThanInFile() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        importCsv(user, account, repeat(COFFEE, 2));
        importCsv(user, account, repeat(COFFEE, 1))
                .andExpect(jsonPath("$.imported").value(0))
                .andExpect(jsonPath("$.skippedDuplicates").value(1))
                .andExpect(jsonPath("$.unmatchedExisting").value(1));
        assertThat(countTransactions(account)).isEqualTo(2);
    }

    @Test
    @DisplayName("IMP-004: одинаковые строки на разных счетах не дубликаты")
    void differentAccounts() throws Exception {
        var user = newUser();
        UUID a = createAccount(user, "Карта");
        UUID b = createAccount(user, "Наличные");
        importCsv(user, a, repeat(COFFEE, 1)).andExpect(jsonPath("$.imported").value(1));
        importCsv(user, b, repeat(COFFEE, 1)).andExpect(jsonPath("$.imported").value(1));
    }

    @Test
    @DisplayName("IMP-004: отличие только регистром описания — не дубликат; пробелы по краям обрезаются")
    void caseSensitiveTrimmed() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        importCsv(user, account, repeat("2026-09-10;-180.00;Кофе\n", 1)).andExpect(jsonPath("$.imported").value(1));
        importCsv(user, account, repeat("2026-09-10;-180.00;КОФЕ\n", 1)).andExpect(jsonPath("$.imported").value(1));
        importCsv(user, account, repeat("2026-09-10;-180.00;  Кофе  \n", 1))
                .andExpect(jsonPath("$.imported").value(0)).andExpect(jsonPath("$.skippedDuplicates").value(1));
    }

    @Test
    @DisplayName("IMP-004: -180, -180.0, -180.00 — один ключ")
    void numericAmountEquality() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        String csv = HEADER + "2026-09-10;-180;Кофе\n2026-09-10;-180.0;Кофе\n2026-09-10;-180.00;Кофе\n";
        importCsv(user, account, csv).andExpect(jsonPath("$.imported").value(3));
        importCsv(user, account, repeat("2026-09-10;-180.0;Кофе\n", 3))
                .andExpect(jsonPath("$.imported").value(0)).andExpect(jsonPath("$.skippedDuplicates").value(3));
    }

    @Test
    @DisplayName("IMP-004: пересекающиеся периоды добавляют только недостающее")
    void overlappingPeriods() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        String february = HEADER + "2026-02-01;-1;A\n2026-02-15;-2;B\n2026-02-20;-3;C\n2026-02-28;-4;D\n";
        importCsv(user, account, february).andExpect(jsonPath("$.imported").value(4));

        String second = HEADER + "2026-02-15;-2;B\n2026-02-20;-3;C\n2026-03-01;-5;E\n2026-03-15;-6;F\n";
        importCsv(user, account, second)
                .andExpect(jsonPath("$.imported").value(2))
                .andExpect(jsonPath("$.skippedDuplicates").value(2))
                .andExpect(jsonPath("$.periodFrom").value("2026-02-15"))
                .andExpect(jsonPath("$.periodTo").value("2026-03-15"))
                // 28.02/D в периоде второго файла, но в нём отсутствует
                .andExpect(jsonPath("$.unmatchedExisting").value(1));
        assertThat(countTransactions(account)).isEqualTo(6);
    }

    @Test
    @DisplayName("IMP-005: imported + skippedDuplicates = totalRows")
    void invariant() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        importCsv(user, account, repeat(COFFEE, 2));
        String csv = IntStream.range(0, 7).mapToObj(i -> COFFEE).collect(Collectors.joining());
        var result = importCsv(user, account, HEADER + csv);
        int imported = read(result, "$.imported");
        int skipped = read(result, "$.skippedDuplicates");
        int total = read(result, "$.totalRows");
        assertThat(imported + skipped).isEqualTo(total).isEqualTo(7);
    }

    @Test
    @DisplayName("IMP-004: дедупликация не трогает уже существующие категории и не удаляет операции вне файла")
    void existingUntouched() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        UUID food = createCategory(user, "Еда", "EXPENSE");
        importCsv(user, account, repeat(COFFEE, 1));
        UUID tx = jdbc.queryForObject("select id from transactions where account_id = ?", UUID.class, account);
        patch(user.token(), "/api/transactions/" + tx, body("categoryId", food.toString())).andExpect(status().isOk());
        createRule(user, "кофе", food);

        importCsv(user, account, HEADER + "2026-09-11;-5;Булка\n")
                .andExpect(jsonPath("$.imported").value(1))
                .andExpect(jsonPath("$.categorizedByRules").value(0));
        assertThat(categoryOf(tx)).isEqualTo(food);
        assertThat(countTransactions(account)).isEqualTo(2);
    }
}
