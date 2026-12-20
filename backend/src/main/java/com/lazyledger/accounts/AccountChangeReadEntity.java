package com.lazyledger.accounts;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "account_change_reads")
@IdClass(AccountChangeReadId.class)
public class AccountChangeReadEntity {

    @Id
    @Column(name = "account_id", nullable = false)
    private UUID accountId;

    @Id
    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "last_read_at", nullable = false)
    private Instant lastReadAt;

    protected AccountChangeReadEntity() {
    }

    public AccountChangeReadEntity(UUID accountId, UUID userId, Instant lastReadAt) {
        this.accountId = accountId;
        this.userId = userId;
        this.lastReadAt = lastReadAt;
    }

    public Instant getLastReadAt() {
        return lastReadAt;
    }

    public void setLastReadAt(Instant lastReadAt) {
        this.lastReadAt = lastReadAt;
    }
}
