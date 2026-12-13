package com.lazyledger.reports;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import com.lazyledger.IntegrationTestBase;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ReportPrecisionTest extends IntegrationTestBase {

    @Test
    @DisplayName("REP-005: 1000 операций по −0.10 дают ровно 100.00")
    void noFloatingPointDrift() throws Exception {
        var user = newUser();
        UUID account = createAccount(user, "Карта");
        UUID imp = insertImport(user, account, 1000);
        jdbc.update("""
                insert into transactions (user_id, account_id, import_id, booked_on, amount, description)
                select ?, ?, ?, date '2026-09-15', -0.10, 'Мелочь ' || g from generate_series(1, 1000) g""",
                user.id(), account, imp);

        get(user.token(), "/api/reports/monthly?month=2026-09")
                .andExpect(jsonPath("$.expense").value("100.00"))
                .andExpect(jsonPath("$.net").value("-100.00"))
                .andExpect(jsonPath("$.expenseByCategory[0].amount").value("100.00"))
                .andExpect(jsonPath("$.expenseByCategory[0].sharePercent").value("100.00"))
                .andExpect(jsonPath("$.expenseByCategory[0].transactionCount").value(1000));
    }
}
