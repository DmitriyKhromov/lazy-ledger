package com.lazyledger.accounts;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AccountRepository extends JpaRepository<AccountEntity, UUID> {

    @Query("""
            select a from AccountEntity a
            where exists (select 1 from AccountMemberEntity m where m.accountId = a.id and m.userId = :userId)""")
    List<AccountEntity> findAccessible(@Param("userId") UUID userId);

    @Query("""
            select a from AccountEntity a
            where a.id = :id
              and exists (select 1 from AccountMemberEntity m where m.accountId = a.id and m.userId = :userId)""")
    Optional<AccountEntity> findAccessible(@Param("id") UUID id, @Param("userId") UUID userId);

    /** Блокировка строки счёта сериализует параллельные импорты в один счёт (IMP-007). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from AccountEntity a where a.id = :id")
    Optional<AccountEntity> findForUpdate(@Param("id") UUID id);

    @Query("""
            select a.id from AccountEntity a
            where exists (select 1 from AccountMemberEntity m where m.accountId = a.id and m.userId = :userId)""")
    List<UUID> findAccessibleIds(@Param("userId") UUID userId);

    @Query("""
            select a.id from AccountEntity a
            where a.kind = com.lazyledger.accounts.AccountKind.PERSONAL
              and exists (select 1 from AccountMemberEntity m where m.accountId = a.id and m.userId = :userId)""")
    List<UUID> findPersonalIds(@Param("userId") UUID userId);

    @Query("""
            select count(a) > 0 from AccountEntity a
            where lower(a.name) = lower(:name)
              and exists (select 1 from AccountMemberEntity m where m.accountId = a.id and m.userId = :userId)""")
    boolean existsVisibleName(@Param("userId") UUID userId, @Param("name") String name);

    @Query("""
            select count(a) > 0 from AccountEntity a
            where lower(a.name) = lower(:name) and a.id <> :excludeId
              and exists (select 1 from AccountMemberEntity m where m.accountId = a.id and m.userId = :userId)""")
    boolean existsVisibleNameExcluding(@Param("userId") UUID userId, @Param("name") String name,
                                       @Param("excludeId") UUID excludeId);

    /** Каскад на операции, импорты, владельцев, контур и журнал выполняет БД (ON DELETE CASCADE). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from AccountEntity a where a.id = :id")
    int deleteByAccountId(@Param("id") UUID id);
}
