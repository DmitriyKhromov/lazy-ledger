package com.lazyledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AccountDeleteTransferTest extends IntegrationTestBase {

    @Test
    @DisplayName("ACC-004: после удаления счёта парная операция остаётся обычной, без перевода и категории")
    void peerSurvivesAsPlainTransaction() throws Exception {
        TestUser user = newUser();
        UUID account1 = createAccount(user, "Счёт 1");
        UUID account2 = createAccount(user, "Счёт 2");
        UUID import1 = insertImport(user, account1, 1);
        UUID import2 = insertImport(user, account2, 1);
        UUID outgoing = insertTx(user, account1, import1, "2026-09-10", "-5000.00", "Перевод");
        UUID incoming = insertTx(user, account2, import2, "2026-09-10", "5000.00", "Перевод");
        UUID transfer = insertTransfer(user, outgoing, incoming);

        delete(user.token(), "/api/accounts/" + account1).andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("select count(*) from transactions where id = ?", Long.class, incoming)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from transfers where id = ?", Long.class, transfer)).isZero();
        assertThat(categoryOf(incoming)).isNull();
    }
}
