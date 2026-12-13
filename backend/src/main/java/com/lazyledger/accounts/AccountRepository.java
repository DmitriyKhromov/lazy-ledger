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

    List<AccountEntity> findByUserId(UUID userId);

    Optional<AccountEntity> findByIdAndUserId(UUID id, UUID userId);

    /** Блокировка строки счёта сериализует параллельные импорты в один счёт (IMP-007). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from AccountEntity a where a.id = :id and a.userId = :userId")
    Optional<AccountEntity> findForUpdate(@Param("id") UUID id, @Param("userId") UUID userId);

    @Query("select a.id from AccountEntity a where a.userId = :userId")
    List<UUID> findIdsByUserId(@Param("userId") UUID userId);

    @Query("select count(a) > 0 from AccountEntity a where a.userId = :userId and lower(a.name) = lower(:name)")
    boolean existsByName(@Param("userId") UUID userId, @Param("name") String name);

    @Query("""
            select count(a) > 0 from AccountEntity a
            where a.userId = :userId and lower(a.name) = lower(:name) and a.id <> :excludeId""")
    boolean existsByNameExcluding(@Param("userId") UUID userId, @Param("name") String name,
                                  @Param("excludeId") UUID excludeId);

    /** Каскад на операции, импорты и переводы выполняет БД (ON DELETE CASCADE). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from AccountEntity a where a.id = :id and a.userId = :userId")
    int deleteOwned(@Param("id") UUID id, @Param("userId") UUID userId);
}
