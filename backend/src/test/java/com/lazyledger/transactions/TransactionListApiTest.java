package com.lazyledger.transactions;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.lazyledger.IntegrationTestBase;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TransactionListApiTest extends IntegrationTestBase {

    @Test
    @DisplayName("TRX-001: 120 операций — страницы по 50, порядок по дате убывания")
    void pagination() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        UUID imp = insertImport(user, account, 120);
        for (int i = 0; i < 120; i++) {
            insertTx(user, account, imp, String.format("2026-%02d-%02d", i % 6 + 1, i % 28 + 1), "-" + (i + 1), "Op " + i);
        }
        get(user.token(), "/api/transactions")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(50)))
                .andExpect(jsonPath("$.totalElements").value(120))
                .andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(50));
        get(user.token(), "/api/transactions?page=2").andExpect(jsonPath("$.content", hasSize(20)));
        get(user.token(), "/api/transactions?size=200").andExpect(jsonPath("$.content", hasSize(120)));
        get(user.token(), "/api/transactions?size=5")
                .andExpect(jsonPath("$.content[0].bookedOn").value("2026-06-28"));
    }

    @Test
    @DisplayName("TRX-001: сортировка и стабильный порядок при равных значениях")
    void sorting() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        UUID imp = insertImport(user, account, 3);
        insertTx(user, account, imp, "2026-09-01", "-30.00", "B");
        insertTx(user, account, imp, "2026-09-01", "-10.00", "C");
        insertTx(user, account, imp, "2026-09-02", "-20.00", "A");

        get(user.token(), "/api/transactions?sort=amount,asc")
                .andExpect(jsonPath("$.content[0].amount").value("-30.00"))
                .andExpect(jsonPath("$.content[2].amount").value("-10.00"));
        get(user.token(), "/api/transactions?sort=description,asc")
                .andExpect(jsonPath("$.content[0].description").value("A"));
        get(user.token(), "/api/transactions?sort=bookedOn,desc")
                .andExpect(jsonPath("$.content[0].description").value("A"));
        String first = text(get(user.token(), "/api/transactions?sort=bookedOn,asc&size=3"));
        String again = text(get(user.token(), "/api/transactions?sort=bookedOn,asc&size=3"));
        org.assertj.core.api.Assertions.assertThat(first).isEqualTo(again);
    }

    @Test
    @DisplayName("TRX-001: некорректные size, page, sort и слишком длинный q дают 400")
    void validation() throws Exception {
        var user = newUser();
        for (String query : new String[] {"size=500", "size=0", "page=-1", "sort=foo,asc", "sort=amount,up",
                "sort=amount", "q=" + "x".repeat(201), "type=BOTH"}) {
            get(user.token(), "/api/transactions?" + query).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
    }

    @Test
    @DisplayName("TRX-001: q без учёта регистра, подстановочные символы не работают")
    void search() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        UUID imp = insertImport(user, account, 4);
        insertTx(user, account, imp, "2026-09-01", "-1", "Кофе");
        insertTx(user, account, imp, "2026-09-01", "-2", "КОФЕ-хаус");
        insertTx(user, account, imp, "2026-09-01", "-3", "Метро");
        insertTx(user, account, imp, "2026-09-01", "-4", "Скидка 100%");

        get(user.token(), "/api/transactions?q=кофе").andExpect(jsonPath("$.totalElements").value(2));
        get(user.token(), "/api/transactions?q=%").andExpect(jsonPath("$.totalElements").value(1));
        get(user.token(), "/api/transactions?q=_").andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    @DisplayName("TRX-001: диапазон дат включает границы")
    void dateRange() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        UUID imp = insertImport(user, account, 4);
        insertTx(user, account, imp, "2026-08-31", "-1", "A");
        insertTx(user, account, imp, "2026-09-01", "-2", "B");
        insertTx(user, account, imp, "2026-09-30", "-3", "C");
        insertTx(user, account, imp, "2026-10-01", "-4", "D");

        get(user.token(), "/api/transactions?from=2026-09-01&to=2026-09-30")
                .andExpect(jsonPath("$.totalElements").value(2));
        get(user.token(), "/api/transactions?from=2026-09-30").andExpect(jsonPath("$.totalElements").value(2));
        get(user.token(), "/api/transactions?to=2026-08-31").andExpect(jsonPath("$.totalElements").value(1));
        get(user.token(), "/api/transactions?from=2026-13-01").andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("TRX-001: uncategorized исключает переводы; transfer, type, categoryId, accountId")
    void filters() throws Exception {
        var user = newUser();
        UUID a = createAccount(user, "Карта");
        UUID b = createAccount(user, "Наличные");
        UUID food = createCategory(user, "Еда", "EXPENSE");
        UUID impA = insertImport(user, a, 4);
        UUID impB = insertImport(user, b, 1);
        UUID out = insertTx(user, a, impA, "2026-09-10", "-5000", "Перевод");
        UUID in = insertTx(user, b, impB, "2026-09-10", "5000", "Перевод");
        UUID plain = insertTx(user, a, impA, "2026-09-11", "-100", "Магазин");
        UUID categorized = insertTx(user, a, impA, "2026-09-12", "-50", "Кофе");
        UUID salary = insertTx(user, a, impA, "2026-09-13", "900", "Зарплата");
        insertTransfer(user, out, in);
        patch(user.token(), "/api/transactions/" + categorized, body("categoryId", food.toString()))
                .andExpect(status().isOk());

        get(user.token(), "/api/transactions?uncategorized=true").andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[?(@.id=='" + plain + "')]").exists())
                .andExpect(jsonPath("$.content[?(@.id=='" + salary + "')]").exists());
        get(user.token(), "/api/transactions?transfer=true").andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].transferId").isNotEmpty());
        get(user.token(), "/api/transactions?transfer=false").andExpect(jsonPath("$.totalElements").value(3));
        get(user.token(), "/api/transactions?type=INCOME").andExpect(jsonPath("$.totalElements").value(2));
        get(user.token(), "/api/transactions?type=EXPENSE").andExpect(jsonPath("$.totalElements").value(3));
        get(user.token(), "/api/transactions?categoryId=" + food).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].categoryName").value("Еда"));
        get(user.token(), "/api/transactions?accountId=" + b).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].accountName").value("Наличные"));
        get(user.token(), "/api/transactions?accountId=" + a + "&type=EXPENSE&uncategorized=true")
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    @DisplayName("TRX-001: фильтр по чужому счёту даёт пустую страницу")
    void foreignAccountFilter() throws Exception {
        var owner = newUser();
        var other = newUser();
        UUID account = createAccount(owner, "Карта");
        insertTx(owner, account, insertImport(owner, account, 1), "2026-09-10", "-1", "A");
        get(other.token(), "/api/transactions?accountId=" + account).andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.content", hasSize(0)));
        get(other.token(), "/api/transactions").andExpect(jsonPath("$.totalElements").value(0));
    }
}
