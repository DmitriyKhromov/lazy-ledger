package com.lazyledger.budgets;

import com.lazyledger.accounts.Contour;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BudgetRepository extends JpaRepository<BudgetEntity, UUID> {

    @Query("""
            select b from BudgetEntity b
            where b.month = :month and (
              (:#{#contour.accountId} is null and b.userId = :#{#contour.userId} and b.accountId is null)
              or (:#{#contour.accountId} is not null and b.accountId = :#{#contour.accountId}))""")
    List<BudgetEntity> findForMonth(@Param("contour") Contour contour, @Param("month") LocalDate month);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            insert into budgets (user_id, category_id, month, amount)
            values (:userId, :categoryId, :month, :amount)
            on conflict (user_id, month, category_id) where account_id is null
            do update set amount = excluded.amount, updated_at = now()""", nativeQuery = true)
    int upsertPersonal(@Param("userId") UUID userId, @Param("categoryId") UUID categoryId,
                       @Param("month") LocalDate month, @Param("amount") BigDecimal amount);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            insert into budgets (account_id, category_id, month, amount)
            values (:accountId, :categoryId, :month, :amount)
            on conflict (account_id, month, category_id) where user_id is null
            do update set amount = excluded.amount, updated_at = now()""", nativeQuery = true)
    int upsertShared(@Param("accountId") UUID accountId, @Param("categoryId") UUID categoryId,
                     @Param("month") LocalDate month, @Param("amount") BigDecimal amount);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            delete from BudgetEntity b
            where b.month = :month and b.categoryId = :categoryId and (
              (:#{#contour.accountId} is null and b.userId = :#{#contour.userId} and b.accountId is null)
              or (:#{#contour.accountId} is not null and b.accountId = :#{#contour.accountId}))""")
    int deleteOne(@Param("contour") Contour contour, @Param("categoryId") UUID categoryId,
                  @Param("month") LocalDate month);
}
