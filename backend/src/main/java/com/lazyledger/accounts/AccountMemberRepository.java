package com.lazyledger.accounts;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AccountMemberRepository extends JpaRepository<AccountMemberEntity, AccountMemberId> {

    boolean existsByAccountIdAndUserId(UUID accountId, UUID userId);

    List<AccountMemberEntity> findByAccountId(UUID accountId);

    List<AccountMemberEntity> findByUserId(UUID userId);

    Optional<AccountMemberEntity> findByAccountIdAndUserId(UUID accountId, UUID userId);

    long countByAccountId(UUID accountId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from AccountMemberEntity m where m.accountId = :accountId and m.userId = :userId")
    int deleteMember(@Param("accountId") UUID accountId, @Param("userId") UUID userId);
}
