package com.lazyledger.transactions;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TransactionRepository
        extends JpaRepository<TransactionEntity, UUID>, JpaSpecificationExecutor<TransactionEntity> {

    long countByAccountId(UUID accountId);

    List<TransactionEntity> findByUserIdAndIdIn(UUID userId, Collection<UUID> ids);

    @Query("""
            select new com.lazyledger.transactions.AccountCount(t.accountId, count(t))
            from TransactionEntity t where t.userId = :userId group by t.accountId""")
    List<AccountCount> countByAccount(@Param("userId") UUID userId);

    /** Существующие операции счёта по ключам в диапазоне дат (дедупликация импорта, IMP-004). */
    @Query("""
            select new com.lazyledger.transactions.KeyCount(t.bookedOn, t.amount, t.description, count(t))
            from TransactionEntity t
            where t.accountId = :accountId and t.bookedOn between :from and :to
            group by t.bookedOn, t.amount, t.description""")
    List<KeyCount> countKeys(@Param("accountId") UUID accountId, @Param("from") LocalDate from,
                             @Param("to") LocalDate to);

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

    /** Правила при импорте (RUL-004): только операции только что созданного импорта. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update TransactionEntity t set t.categoryId = :categoryId
            where t.importId = :importId and t.categoryId is null and t.amount < 0
              and lower(t.description) like concat('%', lower(:pattern), '%') escape '\\'""")
    int applyExpenseRuleToImport(@Param("importId") UUID importId, @Param("pattern") String pattern,
                                 @Param("categoryId") UUID categoryId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update TransactionEntity t set t.categoryId = :categoryId
            where t.importId = :importId and t.categoryId is null and t.amount > 0
              and lower(t.description) like concat('%', lower(:pattern), '%') escape '\\'""")
    int applyIncomeRuleToImport(@Param("importId") UUID importId, @Param("pattern") String pattern,
                                @Param("categoryId") UUID categoryId);

    /**
     * Кандидаты в переводы (TRF-001): расход и приход с противоположными суммами на разных счетах, не
     * состоящие в переводах. Приход в тот же день или на следующий календарный день. В окне каждой половины
     * (расход — этот день и следующий, приход — этот день и предыдущий) должны быть ровно эти две операции.
     */
    @Query("""
            select o, i from TransactionEntity o, TransactionEntity i
            where o.userId = :userId and i.userId = :userId
              and o.amount < 0 and i.amount = -o.amount
              and (i.bookedOn = o.bookedOn or i.bookedOn = o.bookedOn + 1 day)
              and i.accountId <> o.accountId
              and not exists (select 1 from TransferEntity tr
                              where tr.outgoingTransactionId = o.id or tr.incomingTransactionId = o.id
                                 or tr.outgoingTransactionId = i.id or tr.incomingTransactionId = i.id)
              and (select count(x) from TransactionEntity x
                   where x.userId = :userId
                     and (x.bookedOn = o.bookedOn or x.bookedOn = o.bookedOn + 1 day)
                     and (x.amount = o.amount or x.amount = i.amount)
                     and not exists (select 1 from TransferEntity trx
                                     where trx.outgoingTransactionId = x.id or trx.incomingTransactionId = x.id)) = 2
              and (select count(y) from TransactionEntity y
                   where y.userId = :userId
                     and (y.bookedOn = i.bookedOn or y.bookedOn = i.bookedOn - 1 day)
                     and (y.amount = o.amount or y.amount = i.amount)
                     and not exists (select 1 from TransferEntity ytr
                                     where ytr.outgoingTransactionId = y.id or ytr.incomingTransactionId = y.id)) = 2
            order by o.bookedOn desc, o.id asc""")
    List<Object[]> findTransferCandidates(@Param("userId") UUID userId);

    /** Доходы месяца по категориям, без переводов (REP-001, REP-002). */
    @Query("""
            select new com.lazyledger.transactions.CategorySum(t.categoryId, sum(t.amount), count(t))
            from TransactionEntity t
            where t.userId = :userId and t.bookedOn between :from and :to and t.amount > 0
              and not exists (select 1 from TransferEntity tr
                              where tr.outgoingTransactionId = t.id or tr.incomingTransactionId = t.id)
            group by t.categoryId""")
    List<CategorySum> incomeByCategory(@Param("userId") UUID userId, @Param("from") LocalDate from,
                                       @Param("to") LocalDate to);

    /** Расходы месяца по категориям (суммы отрицательные), без переводов. */
    @Query("""
            select new com.lazyledger.transactions.CategorySum(t.categoryId, sum(t.amount), count(t))
            from TransactionEntity t
            where t.userId = :userId and t.bookedOn between :from and :to and t.amount < 0
              and not exists (select 1 from TransferEntity tr
                              where tr.outgoingTransactionId = t.id or tr.incomingTransactionId = t.id)
            group by t.categoryId""")
    List<CategorySum> expenseByCategory(@Param("userId") UUID userId, @Param("from") LocalDate from,
                                        @Param("to") LocalDate to);
}
