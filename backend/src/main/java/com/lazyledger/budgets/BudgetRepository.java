package com.lazyledger.budgets;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BudgetRepository extends JpaRepository<BudgetEntity, UUID> {

    @Query("select b from BudgetEntity b where b.userId = :userId and b.month = :month")
    List<BudgetEntity> findForMonth(@Param("userId") UUID userId, @Param("month") LocalDate month);

    /** Атомарное «создать или заменить»: параллельные PUT не нарушают уникальность. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            insert into budgets (user_id, category_id, month, amount)
            values (:userId, :categoryId, :month, :amount)
            on conflict (user_id, month, category_id)
            do update set amount = excluded.amount, updated_at = now()""", nativeQuery = true)
    int upsert(@Param("userId") UUID userId, @Param("categoryId") UUID categoryId,
               @Param("month") LocalDate month, @Param("amount") BigDecimal amount);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            delete from BudgetEntity b
            where b.userId = :userId and b.month = :month and b.categoryId = :categoryId""")
    int deleteOne(@Param("userId") UUID userId, @Param("categoryId") UUID categoryId,
                  @Param("month") LocalDate month);
}
