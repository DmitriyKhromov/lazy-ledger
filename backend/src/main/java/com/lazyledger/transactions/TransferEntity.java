package com.lazyledger.transactions;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "transfers")
public class TransferEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "outgoing_transaction_id", nullable = false, updatable = false)
    private UUID outgoingTransactionId;

    @Column(name = "incoming_transaction_id", nullable = false, updatable = false)
    private UUID incomingTransactionId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected TransferEntity() {
    }

    public TransferEntity(UUID userId, UUID outgoingTransactionId, UUID incomingTransactionId) {
        this.userId = userId;
        this.outgoingTransactionId = outgoingTransactionId;
        this.incomingTransactionId = incomingTransactionId;
    }

    public UUID getId() {
        return id;
    }

    public UUID getOutgoingTransactionId() {
        return outgoingTransactionId;
    }

    public UUID getIncomingTransactionId() {
        return incomingTransactionId;
    }
}
