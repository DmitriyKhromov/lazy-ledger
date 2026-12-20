package com.lazyledger.accounts;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "account_invitations")
public class AccountInvitationEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "account_id", nullable = false, updatable = false)
    private UUID accountId;

    @Column(name = "inviter_user_id", nullable = false, updatable = false)
    private UUID inviterUserId;

    @Column(name = "invitee_user_id", nullable = false, updatable = false)
    private UUID inviteeUserId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private InvitationStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected AccountInvitationEntity() {
    }

    public AccountInvitationEntity(UUID accountId, UUID inviterUserId, UUID inviteeUserId) {
        this.accountId = accountId;
        this.inviterUserId = inviterUserId;
        this.inviteeUserId = inviteeUserId;
        this.status = InvitationStatus.PENDING;
    }

    public UUID getId() {
        return id;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public UUID getInviterUserId() {
        return inviterUserId;
    }

    public UUID getInviteeUserId() {
        return inviteeUserId;
    }

    public InvitationStatus getStatus() {
        return status;
    }

    public void setStatus(InvitationStatus status) {
        this.status = status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
