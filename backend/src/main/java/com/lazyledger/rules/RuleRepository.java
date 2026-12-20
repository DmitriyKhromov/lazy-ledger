package com.lazyledger.rules;

import com.lazyledger.accounts.Contour;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RuleRepository extends JpaRepository<RuleEntity, UUID> {

    @Query("""
            select r from RuleEntity r
            where (:#{#contour.accountId} is null and r.userId = :#{#contour.userId} and r.accountId is null)
               or (:#{#contour.accountId} is not null and r.accountId = :#{#contour.accountId})
            order by r.position asc""")
    List<RuleEntity> findAllOrdered(@Param("contour") Contour contour);

    Optional<RuleEntity> findById(UUID id);

    @Query("""
            select coalesce(max(r.position), 0) from RuleEntity r
            where (:#{#contour.accountId} is null and r.userId = :#{#contour.userId} and r.accountId is null)
               or (:#{#contour.accountId} is not null and r.accountId = :#{#contour.accountId})""")
    int maxPosition(@Param("contour") Contour contour);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from RuleEntity r where r.id = :id")
    int deleteByRuleId(@Param("id") UUID id);

    /** Временный сдвиг, чтобы уникальные индексы позиций не конфликтовали при перестановке. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update RuleEntity r set r.position = r.position + 100000
            where (:#{#contour.accountId} is null and r.userId = :#{#contour.userId} and r.accountId is null)
               or (:#{#contour.accountId} is not null and r.accountId = :#{#contour.accountId})""")
    int bumpPositions(@Param("contour") Contour contour);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update RuleEntity r set r.position = r.position + 100000
            where r.position > :position and (
              (:#{#contour.accountId} is null and r.userId = :#{#contour.userId} and r.accountId is null)
              or (:#{#contour.accountId} is not null and r.accountId = :#{#contour.accountId}))""")
    int bumpAfter(@Param("contour") Contour contour, @Param("position") int position);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update RuleEntity r set r.position = r.position - 100001
            where r.position > 100000 and (
              (:#{#contour.accountId} is null and r.userId = :#{#contour.userId} and r.accountId is null)
              or (:#{#contour.accountId} is not null and r.accountId = :#{#contour.accountId}))""")
    int settleBumped(@Param("contour") Contour contour);
}
