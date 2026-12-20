package com.lazyledger.imports;

import static org.assertj.core.api.Assertions.assertThat;

import com.lazyledger.IntegrationTestBase;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ImportConcurrencyTest extends IntegrationTestBase {

    @Test
    @DisplayName("IMP-007: два одновременных импорта одного файла дают число операций, равное числу строк")
    void parallelImportsDoNotDuplicate() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        StringBuilder csv = new StringBuilder(HEADER);
        for (int i = 0; i < 2000; i++) {
            csv.append("2026-09-").append(String.format("%02d", i % 28 + 1)).append(";-").append(i + 1)
                    .append(".00;Операция ").append(i).append('\n');
        }
        String content = csv.toString();

        int threads = 4;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            Callable<Integer> task = () -> {
                start.await();
                return importCsv(user, account, content).andReturn().getResponse().getStatus();
            };
            futures.add(pool.submit(task));
        }
        start.countDown();
        for (Future<Integer> future : futures) {
            assertThat(future.get()).isEqualTo(201);
        }
        pool.shutdown();

        assertThat(countTransactions(account)).isEqualTo(2000);
        assertThat(jdbc.queryForObject("select count(*) from imports where account_id = ?", Long.class, account))
                .isEqualTo(threads);
        assertThat(jdbc.queryForObject("select sum(imported) from imports where account_id = ?", Long.class, account))
                .isEqualTo(2000L);
    }

    @Test
    @DisplayName("IMP-007: два владельца одновременно загружают один файл в общий счёт без дублей")
    void twoOwnersParallelImport() throws Exception {
        var owner = newUser();
        var partner = newUser();
        UUID account = createSharedAccount(owner, "Семья");
        inviteAndAccept(owner, partner, account);
        String content = HEADER + "2026-09-10;-10.00;Кофе\n2026-09-11;-20.00;Чай\n";

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        Future<Integer> first = pool.submit(() -> {
            start.await();
            return importCsv(owner, account, content).andReturn().getResponse().getStatus();
        });
        Future<Integer> second = pool.submit(() -> {
            start.await();
            return importCsv(partner, account, content).andReturn().getResponse().getStatus();
        });
        start.countDown();
        assertThat(first.get()).isEqualTo(201);
        assertThat(second.get()).isEqualTo(201);
        pool.shutdown();
        assertThat(countTransactions(account)).isEqualTo(2);
    }
}
