package com.lazyledger.accounts;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AccountChangeRepository extends JpaRepository<AccountChangeEntity, UUID> {

    @Query("""
            select c from AccountChangeEntity c
            where c.accountId = :accountId and c.createdAt >= :visibleFrom
            order by c.createdAt desc, c.id desc""")
    Page<AccountChangeEntity> findVisible(@Param("accountId") UUID accountId, @Param("visibleFrom") Instant visibleFrom,
                                          Pageable pageable);

    @Query("""
            select count(c) from AccountChangeEntity c
            where c.accountId = :accountId
              and c.createdAt >= :visibleFrom
              and c.createdAt > :after
              and (c.actorUserId is null or c.actorUserId <> :userId)""")
    long countUnread(@Param("accountId") UUID accountId, @Param("userId") UUID userId,
                     @Param("visibleFrom") Instant visibleFrom, @Param("after") Instant after);
}
