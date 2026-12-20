package com.lazyledger.accounts;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AccountChangeReadRepository extends JpaRepository<AccountChangeReadEntity, AccountChangeReadId> {

    Optional<AccountChangeReadEntity> findByAccountIdAndUserId(UUID accountId, UUID userId);
}
