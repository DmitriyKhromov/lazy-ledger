package com.lazyledger.transactions;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.lazyledger.IntegrationTestBase;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TransferSuggestionTest extends IntegrationTestBase {

    private record Setup(TestUser user, UUID a, UUID b, UUID c, UUID impA, UUID impB, UUID impC) {
    }

    private Setup setup() throws Exception {
        var user = newUser();
        UUID a = createAccount(user, "A");
        UUID b = createAccount(user, "B");
        UUID c = createAccount(user, "C");
        return new Setup(user, a, b, c, insertImport(user, a, 5), insertImport(user, b, 5), insertImport(user, c, 5));
    }

    @Test
    @DisplayName("TRF-001: -5000 на A и +5000 на B в один день — одно предложение")
    void simplePair() throws Exception {
        var s = setup();
        UUID out = insertTx(s.user(), s.a(), s.impA(), "2026-09-10", "-5000", "Перевод");
        UUID in = insertTx(s.user(), s.b(), s.impB(), "2026-09-10", "5000", "Пополнение");
        get(s.user().token(), "/api/transfers/suggestions").andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].outgoing.id").value(out.toString()))
                .andExpect(jsonPath("$[0].incoming.id").value(in.toString()))
                .andExpect(jsonPath("$[0].outgoing.accountName").value("A"))
                .andExpect(jsonPath("$[0].incoming.amount").value("5000.00"));
    }

    @Test
    @DisplayName("TRF-001: тот же счёт — предложения нет")
    void sameAccount() throws Exception {
        var s = setup();
        insertTx(s.user(), s.a(), s.impA(), "2026-09-10", "-5000", "X");
        insertTx(s.user(), s.a(), s.impA(), "2026-09-10", "5000", "Y");
        get(s.user().token(), "/api/transfers/suggestions").andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    @DisplayName("TRF-001: неоднозначность (два входящих или два исходящих) — предложения нет")
    void ambiguous() throws Exception {
        var s = setup();
        insertTx(s.user(), s.a(), s.impA(), "2026-09-10", "-5000", "X");
        insertTx(s.user(), s.b(), s.impB(), "2026-09-10", "5000", "Y");
        insertTx(s.user(), s.c(), s.impC(), "2026-09-10", "5000", "Z");
        insertTx(s.user(), s.a(), s.impA(), "2026-09-11", "-700", "P");
        insertTx(s.user(), s.a(), s.impA(), "2026-09-11", "-700", "Q");
        insertTx(s.user(), s.b(), s.impB(), "2026-09-11", "700", "R");
        get(s.user().token(), "/api/transfers/suggestions").andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    @DisplayName("TRF-001: разные даты — предложения нет")
    void differentDates() throws Exception {
        var s = setup();
        insertTx(s.user(), s.a(), s.impA(), "2026-09-10", "-5000", "X");
        insertTx(s.user(), s.b(), s.impB(), "2026-09-11", "5000", "Y");
        get(s.user().token(), "/api/transfers/suggestions").andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    @DisplayName("TRF-001: операции, уже состоящие в переводе, не предлагаются")
    void alreadyTransferred() throws Exception {
        var s = setup();
        UUID out = insertTx(s.user(), s.a(), s.impA(), "2026-09-10", "-5000", "X");
        UUID in = insertTx(s.user(), s.b(), s.impB(), "2026-09-10", "5000", "Y");
        insertTransfer(s.user(), out, in);
        get(s.user().token(), "/api/transfers/suggestions").andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    @DisplayName("TRF-001: после связывания лишней пары неоднозначность исчезает; порядок по дате убывания")
    void ambiguityResolvedAndOrdering() throws Exception {
        var s = setup();
        UUID out1 = insertTx(s.user(), s.a(), s.impA(), "2026-09-10", "-5000", "X");
        UUID in1 = insertTx(s.user(), s.b(), s.impB(), "2026-09-10", "5000", "Y");
        UUID in2 = insertTx(s.user(), s.c(), s.impC(), "2026-09-10", "5000", "Z");
        UUID out2 = insertTx(s.user(), s.a(), s.impA(), "2026-09-20", "-300", "W");
        UUID in3 = insertTx(s.user(), s.c(), s.impC(), "2026-09-20", "300", "V");
        get(s.user().token(), "/api/transfers/suggestions").andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].outgoing.id").value(out2.toString()));

        post(s.user().token(), "/api/transfers", body("outgoingTransactionId", out1, "incomingTransactionId", in1))
                .andExpect(status().isCreated());
        get(s.user().token(), "/api/transfers/suggestions").andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].incoming.id").value(in3.toString()));
        org.assertj.core.api.Assertions.assertThat(in2).isNotNull();
    }

    @Test
    @DisplayName("TRF-001: предложения чужого пользователя не видны")
    void isolation() throws Exception {
        var s = setup();
        insertTx(s.user(), s.a(), s.impA(), "2026-09-10", "-5000", "X");
        insertTx(s.user(), s.b(), s.impB(), "2026-09-10", "5000", "Y");
        var other = newUser();
        get(other.token(), "/api/transfers/suggestions").andExpect(jsonPath("$", hasSize(0)));
    }
}
