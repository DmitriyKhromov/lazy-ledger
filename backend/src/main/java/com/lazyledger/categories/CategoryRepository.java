package com.lazyledger.categories;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CategoryRepository extends JpaRepository<CategoryEntity, UUID> {

    List<CategoryEntity> findByUserId(UUID userId);

    List<CategoryEntity> findByUserIdAndType(UUID userId, CategoryType type);

    Optional<CategoryEntity> findByIdAndUserId(UUID id, UUID userId);

    @Query("select count(c) > 0 from CategoryEntity c where c.userId = :userId and lower(c.name) = lower(:name)")
    boolean existsByName(@Param("userId") UUID userId, @Param("name") String name);

    @Query("""
            select count(c) > 0 from CategoryEntity c
            where c.userId = :userId and lower(c.name) = lower(:name) and c.id <> :excludeId""")
    boolean existsByNameExcluding(@Param("userId") UUID userId, @Param("name") String name,
                                  @Param("excludeId") UUID excludeId);

    /**
     * Операции категории становятся неразнесёнными (ON DELETE SET NULL), правила и бюджеты
     * удаляются каскадом БД.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from CategoryEntity c where c.id = :id and c.userId = :userId")
    int deleteOwned(@Param("id") UUID id, @Param("userId") UUID userId);
}
