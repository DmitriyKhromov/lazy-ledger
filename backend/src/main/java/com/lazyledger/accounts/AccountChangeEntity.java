package com.lazyledger.accounts;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "account_changes")
public class AccountChangeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "account_id", nullable = false, updatable = false)
    private UUID accountId;

    @Column(name = "actor_user_id")
    private UUID actorUserId;

    @Column(nullable = false, length = 32)
    private String action;

    @Column(nullable = false, length = 500)
    private String summary;

    @Column(name = "import_id")
    private UUID importId;

    @Column(name = "affected_count")
    private Integer affectedCount;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected AccountChangeEntity() {
    }

    public AccountChangeEntity(UUID accountId, UUID actorUserId, String action, String summary, UUID importId,
                               Integer affectedCount) {
        this.accountId = accountId;
        this.actorUserId = actorUserId;
        this.action = action;
        this.summary = summary;
        this.importId = importId;
        this.affectedCount = affectedCount;
    }

    public UUID getId() {
        return id;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public UUID getActorUserId() {
        return actorUserId;
    }

    public String getAction() {
        return action;
    }

    public String getSummary() {
        return summary;
    }

    public UUID getImportId() {
        return importId;
    }

    public Integer getAffectedCount() {
        return affectedCount;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
