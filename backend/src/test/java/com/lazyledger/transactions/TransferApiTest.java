package com.lazyledger.transactions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.lazyledger.IntegrationTestBase;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TransferApiTest extends IntegrationTestBase {

    private record Setup(TestUser user, UUID a, UUID b, UUID impA, UUID impB) {
    }

    private Setup setup() throws Exception {
        var user = newUser();
        UUID a = createAccount(user, "A");
        UUID b = createAccount(user, "B");
        return new Setup(user, a, b, insertImport(user, a, 5), insertImport(user, b, 5));
    }

    private org.springframework.test.web.servlet.ResultActions create(TestUser user, Object out, Object in)
            throws Exception {
        return post(user.token(), "/api/transfers", body("outgoingTransactionId", out, "incomingTransactionId", in));
    }

    @Test
    @DisplayName("TRF-002: корректная пара — 201, у обеих операций transferId, категории сброшены")
    void create() throws Exception {
        var s = setup();
        UUID food = createCategory(s.user(), "Еда", "EXPENSE");
        UUID salary = createCategory(s.user(), "Зарплата", "INCOME");
        UUID out = insertTx(s.user(), s.a(), s.impA(), "2026-09-10", "-5000", "Перевод");
        UUID in = insertTx(s.user(), s.b(), s.impB(), "2026-09-11", "5000.00", "Пополнение");
        patch(s.user().token(), "/api/transactions/" + out, body("categoryId", food.toString()));
        patch(s.user().token(), "/api/transactions/" + in, body("categoryId", salary.toString()));

        String id = read(create(s.user(), out, in)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.outgoing.id").value(out.toString()))
                .andExpect(jsonPath("$.outgoing.transferId").isNotEmpty())
                .andExpect(jsonPath("$.incoming.transferId").isNotEmpty())
                .andExpect(jsonPath("$.outgoing.categoryId").isEmpty()), "$.id");
        assertThat(categoryOf(out)).isNull();
        assertThat(categoryOf(in)).isNull();
        get(s.user().token(), "/api/transactions?transfer=true").andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].transferId").value(id));
    }

    @Test
    @DisplayName("TRF-002: операция уже в переводе — 409")
    void alreadyInTransfer() throws Exception {
        var s = setup();
        UUID out = insertTx(s.user(), s.a(), s.impA(), "2026-09-10", "-5000", "X");
        UUID in = insertTx(s.user(), s.b(), s.impB(), "2026-09-10", "5000", "Y");
        UUID in2 = insertTx(s.user(), s.b(), s.impB(), "2026-09-10", "5000", "Z");
        UUID out2 = insertTx(s.user(), s.a(), s.impA(), "2026-09-10", "-5000", "W");
        create(s.user(), out, in).andExpect(status().isCreated());
        create(s.user(), out, in2).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TRANSACTION_ALREADY_IN_TRANSFER"));
        create(s.user(), out2, in).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TRANSACTION_ALREADY_IN_TRANSFER"));
    }

    @Test
    @DisplayName("TRF-002: невалидные пары — 400 INVALID_TRANSFER")
    void invalid() throws Exception {
        var s = setup();
        UUID out = insertTx(s.user(), s.a(), s.impA(), "2026-09-10", "-5000", "X");
        UUID sameAccountIn = insertTx(s.user(), s.a(), s.impA(), "2026-09-10", "5000", "Y");
        UUID wrongAmountIn = insertTx(s.user(), s.b(), s.impB(), "2026-09-10", "4999.99", "Z");
        UUID in = insertTx(s.user(), s.b(), s.impB(), "2026-09-10", "5000", "W");
        UUID otherOut = insertTx(s.user(), s.b(), s.impB(), "2026-09-10", "-5000", "V");

        create(s.user(), out, sameAccountIn).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_TRANSFER")).andExpect(jsonPath("$.detail").isNotEmpty());
        create(s.user(), out, wrongAmountIn).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_TRANSFER"));
        create(s.user(), in, out).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_TRANSFER"));
        create(s.user(), out, otherOut).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_TRANSFER"));
        create(s.user(), out, out).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_TRANSFER"));
        get(s.user().token(), "/api/transfers").andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    @DisplayName("TRF-002: чужая или несуществующая операция — 404; пустое тело — 400 VALIDATION_ERROR")
    void foreignAndMissing() throws Exception {
        var s = setup();
        var other = newUser();
        UUID otherAccount = createAccount(other, "Чужой");
        UUID foreignIn = insertTx(other, otherAccount, insertImport(other, otherAccount, 1), "2026-09-10", "5000", "F");
        UUID out = insertTx(s.user(), s.a(), s.impA(), "2026-09-10", "-5000", "X");

        create(s.user(), out, foreignIn).andExpect(status().isNotFound());
        create(s.user(), out, UUID.randomUUID()).andExpect(status().isNotFound());
        post(s.user().token(), "/api/transfers", "{}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    @DisplayName("TRF-003: список по дате исходящей операции по убыванию; удаление возвращает операции в учёт")
    void listAndDelete() throws Exception {
        var s = setup();
        UUID out1 = insertTx(s.user(), s.a(), s.impA(), "2026-09-01", "-100", "X");
        UUID in1 = insertTx(s.user(), s.b(), s.impB(), "2026-09-01", "100", "Y");
        UUID out2 = insertTx(s.user(), s.a(), s.impA(), "2026-09-20", "-200", "Z");
        UUID in2 = insertTx(s.user(), s.b(), s.impB(), "2026-09-21", "200", "W");
        String first = read(create(s.user(), out1, in1), "$.id");
        String second = read(create(s.user(), out2, in2), "$.id");

        get(s.user().token(), "/api/transfers").andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].id").value(second))
                .andExpect(jsonPath("$[0].incoming.bookedOn").value("2026-09-21"))
                .andExpect(jsonPath("$[1].id").value(first));

        delete(s.user().token(), "/api/transfers/" + first).andExpect(status().isNoContent());
        get(s.user().token(), "/api/transfers").andExpect(jsonPath("$", hasSize(1)));
        get(s.user().token(), "/api/transactions?uncategorized=true").andExpect(jsonPath("$.totalElements").value(2));
        assertThat(categoryOf(out1)).isNull();
        // операции можно связать заново
        create(s.user(), out1, in1).andExpect(status().isCreated());
    }

    @Test
    @DisplayName("TRF-003: чужой перевод — 404 при удалении, не виден в списке")
    void foreignTransfer() throws Exception {
        var s = setup();
        var other = newUser();
        UUID out = insertTx(s.user(), s.a(), s.impA(), "2026-09-01", "-100", "X");
        UUID in = insertTx(s.user(), s.b(), s.impB(), "2026-09-01", "100", "Y");
        String id = read(create(s.user(), out, in), "$.id");
        delete(other.token(), "/api/transfers/" + id).andExpect(status().isNotFound());
        delete(s.user().token(), "/api/transfers/" + UUID.randomUUID()).andExpect(status().isNotFound());
        get(other.token(), "/api/transfers").andExpect(jsonPath("$", hasSize(0)));
        get(s.user().token(), "/api/transfers").andExpect(jsonPath("$", hasSize(1)));
    }
}
