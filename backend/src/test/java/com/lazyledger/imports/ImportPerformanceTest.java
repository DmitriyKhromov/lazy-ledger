package com.lazyledger.imports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.lazyledger.IntegrationTestBase;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ImportPerformanceTest extends IntegrationTestBase {

    @Test
    @DisplayName("NFR-003: импорт 50 000 строк с правилами укладывается в 10 секунд")
    void fiftyThousandRows() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        UUID category = createCategory(user, "Еда", "EXPENSE");
        createRule(user, "операция 1", category);
        createRule(user, "операция 2", category);

        StringBuilder csv = new StringBuilder(HEADER);
        for (int i = 0; i < 50_000; i++) {
            csv.append("2026-").append(String.format("%02d", i % 12 + 1)).append('-')
                    .append(String.format("%02d", i % 28 + 1)).append(";-").append(i + 1).append(".50;Операция ")
                    .append(i).append('\n');
        }
        byte[] data = csv.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);

        long started = System.nanoTime();
        importBytes(user, account, data).andExpect(status().isCreated());
        Duration elapsed = Duration.ofNanos(System.nanoTime() - started);

        assertThat(countTransactions(account)).isEqualTo(50_000);
        assertThat(elapsed).isLessThan(Duration.ofSeconds(10));
    }
}
