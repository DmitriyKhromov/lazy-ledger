package com.lazyledger.imports;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ImportRepository extends JpaRepository<ImportEntity, UUID> {

    @Query("select i from ImportEntity i where i.userId = :userId order by i.createdAt desc, i.id desc")
    List<ImportEntity> findAllByUser(@Param("userId") UUID userId);

    @Query("""
            select i from ImportEntity i where i.userId = :userId and i.accountId = :accountId
            order by i.createdAt desc, i.id desc""")
    List<ImportEntity> findAllByUserAndAccount(@Param("userId") UUID userId, @Param("accountId") UUID accountId);

    Optional<ImportEntity> findByIdAndUserId(UUID id, UUID userId);

    boolean existsByIdAndUserId(UUID id, UUID userId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update ImportEntity i set i.categorizedByRules = :count where i.id = :id")
    int updateCategorized(@Param("id") UUID id, @Param("count") int count);
}
