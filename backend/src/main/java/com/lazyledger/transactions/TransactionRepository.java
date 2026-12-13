package com.lazyledger.transactions;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TransactionRepository extends JpaRepository<TransactionEntity, UUID> {

    long countByAccountId(UUID accountId);

    @Query("""
            select new com.lazyledger.transactions.AccountCount(t.accountId, count(t))
            from TransactionEntity t where t.userId = :userId group by t.accountId""")
    List<AccountCount> countByAccount(@Param("userId") UUID userId);

    /**
     * Назначает категорию расхода неразнесённым операциям (сумма меньше нуля), не являющимся переводами,
     * описание которых содержит подстроку {@code pattern} (без учёта регистра; {@code pattern} уже
     * экранирован для LIKE символом '\'). Применяется правило за правилом в порядке приоритета, поэтому
     * операция получает категорию первого подходящего правила (RUL-005).
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update TransactionEntity t set t.categoryId = :categoryId
            where t.userId = :userId and t.categoryId is null and t.accountId in :accountIds
              and t.amount < 0
              and lower(t.description) like concat('%', lower(:pattern), '%') escape '\\'
              and not exists (select 1 from TransferEntity tr
                              where tr.outgoingTransactionId = t.id or tr.incomingTransactionId = t.id)""")
    int applyExpenseRule(@Param("userId") UUID userId, @Param("accountIds") Collection<UUID> accountIds,
                         @Param("pattern") String pattern, @Param("categoryId") UUID categoryId);

    /** То же для категорий доходов (сумма больше нуля). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update TransactionEntity t set t.categoryId = :categoryId
            where t.userId = :userId and t.categoryId is null and t.accountId in :accountIds
              and t.amount > 0
              and lower(t.description) like concat('%', lower(:pattern), '%') escape '\\'
              and not exists (select 1 from TransferEntity tr
                              where tr.outgoingTransactionId = t.id or tr.incomingTransactionId = t.id)""")
    int applyIncomeRule(@Param("userId") UUID userId, @Param("accountIds") Collection<UUID> accountIds,
                        @Param("pattern") String pattern, @Param("categoryId") UUID categoryId);
}
