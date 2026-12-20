package com.lazyledger.categories;

import com.lazyledger.accounts.Contour;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CategoryRepository extends JpaRepository<CategoryEntity, UUID> {

    @Query("""
            select c from CategoryEntity c
            where (:#{#contour.accountId} is null and c.userId = :#{#contour.userId} and c.accountId is null)
               or (:#{#contour.accountId} is not null and c.accountId = :#{#contour.accountId})""")
    List<CategoryEntity> findInContour(@Param("contour") Contour contour);

    @Query("""
            select c from CategoryEntity c
            where c.type = :type and (
              (:#{#contour.accountId} is null and c.userId = :#{#contour.userId} and c.accountId is null)
              or (:#{#contour.accountId} is not null and c.accountId = :#{#contour.accountId}))""")
    List<CategoryEntity> findInContourAndType(@Param("contour") Contour contour, @Param("type") CategoryType type);

    @Query("""
            select c from CategoryEntity c
            where (c.userId = :userId and c.accountId is null)
               or c.accountId in (
                    select a.id from AccountEntity a
                    where a.kind = com.lazyledger.accounts.AccountKind.SHARED
                      and exists (select 1 from AccountMemberEntity m
                                  where m.accountId = a.id and m.userId = :userId))""")
    List<CategoryEntity> findAccessible(@Param("userId") UUID userId);

    Optional<CategoryEntity> findById(UUID id);

    @Query("""
            select count(c) > 0 from CategoryEntity c
            where lower(c.name) = lower(:name) and (
              (:#{#contour.accountId} is null and c.userId = :#{#contour.userId} and c.accountId is null)
              or (:#{#contour.accountId} is not null and c.accountId = :#{#contour.accountId}))""")
    boolean existsByName(@Param("contour") Contour contour, @Param("name") String name);

    @Query("""
            select count(c) > 0 from CategoryEntity c
            where lower(c.name) = lower(:name) and c.id <> :excludeId and (
              (:#{#contour.accountId} is null and c.userId = :#{#contour.userId} and c.accountId is null)
              or (:#{#contour.accountId} is not null and c.accountId = :#{#contour.accountId}))""")
    boolean existsByNameExcluding(@Param("contour") Contour contour, @Param("name") String name,
                                  @Param("excludeId") UUID excludeId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from CategoryEntity c where c.id = :id")
    int deleteByCategoryId(@Param("id") UUID id);
}
