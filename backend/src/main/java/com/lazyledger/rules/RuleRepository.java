package com.lazyledger.rules;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RuleRepository extends JpaRepository<RuleEntity, UUID> {

    @Query("select r from RuleEntity r where r.userId = :userId order by r.position asc")
    List<RuleEntity> findAllOrdered(@Param("userId") UUID userId);

    Optional<RuleEntity> findByIdAndUserId(UUID id, UUID userId);

    @Query("select coalesce(max(r.position), 0) from RuleEntity r where r.userId = :userId")
    int maxPosition(@Param("userId") UUID userId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from RuleEntity r where r.id = :id and r.userId = :userId")
    int deleteOwned(@Param("id") UUID id, @Param("userId") UUID userId);

    /** Сдвиг позиций после удаления правила; уникальность (user_id, position) проверяется отложенно. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update RuleEntity r set r.position = r.position - 1 where r.userId = :userId and r.position > :position")
    int shiftAfter(@Param("userId") UUID userId, @Param("position") int position);
}
