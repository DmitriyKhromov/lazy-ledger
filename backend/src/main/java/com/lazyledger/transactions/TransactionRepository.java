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

    @Query("""
            select t from TransactionEntity t
            where t.id in :ids
              and exists (select 1 from AccountMemberEntity m
                          where m.accountId = t.accountId and m.userId = :userId)""")
    List<TransactionEntity> findAccessibleByIdIn(@Param("userId") UUID userId, @Param("ids") Collection<UUID> ids);

    @Query("""
            select new com.lazyledger.transactions.AccountCount(t.accountId, count(t))
            from TransactionEntity t
            where exists (select 1 from AccountMemberEntity m
                          where m.accountId = t.accountId and m.userId = :userId)
            group by t.accountId""")
    List<AccountCount> countByAccount(@Param("userId") UUID userId);

    /** Существующие операции счёта по ключам в диапазоне дат (дедупликация импорта, IMP-004). */
    @Query("""
            select new com.lazyledger.transactions.KeyCount(t.bookedOn, t.amount, t.description, count(t))
            from TransactionEntity t
            where t.accountId = :accountId and t.bookedOn between :from and :to
            group by t.bookedOn, t.amount, t.description""")
    List<KeyCount> countKeys(@Param("accountId") UUID accountId, @Param("from") LocalDate from,
                             @Param("to") LocalDate to);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update TransactionEntity t set t.categoryId = :categoryId
            where t.categoryId is null and t.accountId in :accountIds
              and t.amount < 0
              and lower(t.description) like concat('%', lower(:pattern), '%') escape '\\'
              and not exists (select 1 from TransferEntity tr
                              where tr.outgoingTransactionId = t.id or tr.incomingTransactionId = t.id)""")
    int applyExpenseRule(@Param("accountIds") Collection<UUID> accountIds,
                         @Param("pattern") String pattern, @Param("categoryId") UUID categoryId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update TransactionEntity t set t.categoryId = :categoryId
            where t.categoryId is null and t.accountId in :accountIds
              and t.amount > 0
              and lower(t.description) like concat('%', lower(:pattern), '%') escape '\\'
              and not exists (select 1 from TransferEntity tr
                              where tr.outgoingTransactionId = t.id or tr.incomingTransactionId = t.id)""")
    int applyIncomeRule(@Param("accountIds") Collection<UUID> accountIds,
                        @Param("pattern") String pattern, @Param("categoryId") UUID categoryId);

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
     * Кандидаты в переводы (TRF-001): только операции личных счетов пользователя.
     */
    @Query("""
            select o, i from TransactionEntity o, TransactionEntity i, AccountEntity ao, AccountEntity ai
            where ao.id = o.accountId and ai.id = i.accountId
              and ao.kind = com.lazyledger.accounts.AccountKind.PERSONAL
              and ai.kind = com.lazyledger.accounts.AccountKind.PERSONAL
              and exists (select 1 from AccountMemberEntity mo where mo.accountId = o.accountId and mo.userId = :userId)
              and exists (select 1 from AccountMemberEntity mi where mi.accountId = i.accountId and mi.userId = :userId)
              and o.amount < 0 and i.amount = -o.amount
              and (i.bookedOn = o.bookedOn or i.bookedOn = o.bookedOn + 1 day)
              and i.accountId <> o.accountId
              and not exists (select 1 from TransferEntity tr
                              where tr.outgoingTransactionId = o.id or tr.incomingTransactionId = o.id
                                 or tr.outgoingTransactionId = i.id or tr.incomingTransactionId = i.id)
              and (select count(x) from TransactionEntity x, AccountEntity ax
                   where ax.id = x.accountId and ax.kind = com.lazyledger.accounts.AccountKind.PERSONAL
                     and exists (select 1 from AccountMemberEntity mx
                                 where mx.accountId = x.accountId and mx.userId = :userId)
                     and (x.bookedOn = o.bookedOn or x.bookedOn = o.bookedOn + 1 day)
                     and (x.amount = o.amount or x.amount = i.amount)
                     and not exists (select 1 from TransferEntity trx
                                     where trx.outgoingTransactionId = x.id or trx.incomingTransactionId = x.id)) = 2
              and (select count(y) from TransactionEntity y, AccountEntity ay
                   where ay.id = y.accountId and ay.kind = com.lazyledger.accounts.AccountKind.PERSONAL
                     and exists (select 1 from AccountMemberEntity my
                                 where my.accountId = y.accountId and my.userId = :userId)
                     and (y.bookedOn = i.bookedOn or y.bookedOn = i.bookedOn - 1 day)
                     and (y.amount = o.amount or y.amount = i.amount)
                     and not exists (select 1 from TransferEntity ytr
                                     where ytr.outgoingTransactionId = y.id or ytr.incomingTransactionId = y.id)) = 2
            order by o.bookedOn desc, o.id asc""")
    List<Object[]> findTransferCandidates(@Param("userId") UUID userId);

    @Query("""
            select new com.lazyledger.transactions.CategorySum(t.categoryId, sum(t.amount), count(t))
            from TransactionEntity t, AccountEntity a
            where a.id = t.accountId and a.kind = com.lazyledger.accounts.AccountKind.PERSONAL
              and exists (select 1 from AccountMemberEntity m where m.accountId = a.id and m.userId = :userId)
              and t.bookedOn between :from and :to and t.amount > 0
              and not exists (select 1 from TransferEntity tr
                              where tr.outgoingTransactionId = t.id or tr.incomingTransactionId = t.id)
            group by t.categoryId""")
    List<CategorySum> incomeByCategoryPersonal(@Param("userId") UUID userId, @Param("from") LocalDate from,
                                               @Param("to") LocalDate to);

    @Query("""
            select new com.lazyledger.transactions.CategorySum(t.categoryId, sum(t.amount), count(t))
            from TransactionEntity t, AccountEntity a
            where a.id = t.accountId and a.kind = com.lazyledger.accounts.AccountKind.PERSONAL
              and exists (select 1 from AccountMemberEntity m where m.accountId = a.id and m.userId = :userId)
              and t.bookedOn between :from and :to and t.amount < 0
              and not exists (select 1 from TransferEntity tr
                              where tr.outgoingTransactionId = t.id or tr.incomingTransactionId = t.id)
            group by t.categoryId""")
    List<CategorySum> expenseByCategoryPersonal(@Param("userId") UUID userId, @Param("from") LocalDate from,
                                                @Param("to") LocalDate to);

    @Query("""
            select new com.lazyledger.transactions.CategorySum(t.categoryId, sum(t.amount), count(t))
            from TransactionEntity t
            where t.accountId = :accountId and t.bookedOn between :from and :to and t.amount > 0
            group by t.categoryId""")
    List<CategorySum> incomeByCategoryAccount(@Param("accountId") UUID accountId, @Param("from") LocalDate from,
                                              @Param("to") LocalDate to);

    @Query("""
            select new com.lazyledger.transactions.CategorySum(t.categoryId, sum(t.amount), count(t))
            from TransactionEntity t
            where t.accountId = :accountId and t.bookedOn between :from and :to and t.amount < 0
            group by t.categoryId""")
    List<CategorySum> expenseByCategoryAccount(@Param("accountId") UUID accountId, @Param("from") LocalDate from,
                                               @Param("to") LocalDate to);
}
