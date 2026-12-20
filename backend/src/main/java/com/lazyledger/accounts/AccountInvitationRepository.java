package com.lazyledger.accounts;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AccountInvitationRepository extends JpaRepository<AccountInvitationEntity, UUID> {

    Optional<AccountInvitationEntity> findByAccountIdAndStatus(UUID accountId, InvitationStatus status);

    List<AccountInvitationEntity> findByInviteeUserIdAndStatusOrderByCreatedAtDesc(UUID inviteeUserId,
                                                                                  InvitationStatus status);

    Optional<AccountInvitationEntity> findByIdAndInviteeUserIdAndStatus(UUID id, UUID inviteeUserId,
                                                                       InvitationStatus status);

    Optional<AccountInvitationEntity> findByIdAndAccountIdAndStatus(UUID id, UUID accountId, InvitationStatus status);
}
