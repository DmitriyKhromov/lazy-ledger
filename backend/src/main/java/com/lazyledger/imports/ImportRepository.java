package com.lazyledger.imports;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ImportRepository extends JpaRepository<ImportEntity, UUID> {

    @Query("""
            select i from ImportEntity i
            where exists (select 1 from AccountMemberEntity m
                          where m.accountId = i.accountId and m.userId = :userId)
            order by i.createdAt desc, i.id desc""")
    List<ImportEntity> findAllAccessible(@Param("userId") UUID userId);

    @Query("""
            select i from ImportEntity i
            where i.accountId = :accountId
              and exists (select 1 from AccountMemberEntity m
                          where m.accountId = i.accountId and m.userId = :userId)
            order by i.createdAt desc, i.id desc""")
    List<ImportEntity> findAllAccessibleByAccount(@Param("userId") UUID userId, @Param("accountId") UUID accountId);

    @Query("""
            select i from ImportEntity i
            where i.id = :id
              and exists (select 1 from AccountMemberEntity m
                          where m.accountId = i.accountId and m.userId = :userId)""")
    Optional<ImportEntity> findAccessible(@Param("id") UUID id, @Param("userId") UUID userId);

    @Query("""
            select count(i) > 0 from ImportEntity i
            where i.id = :id
              and exists (select 1 from AccountMemberEntity m
                          where m.accountId = i.accountId and m.userId = :userId)""")
    boolean existsAccessible(@Param("id") UUID id, @Param("userId") UUID userId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update ImportEntity i set i.categorizedByRules = :count where i.id = :id")
    int updateCategorized(@Param("id") UUID id, @Param("count") int count);
}
