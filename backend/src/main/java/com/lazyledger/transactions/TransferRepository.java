package com.lazyledger.transactions;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TransferRepository extends JpaRepository<TransferEntity, UUID> {

    List<TransferEntity> findByUserId(UUID userId);

    Optional<TransferEntity> findByIdAndUserId(UUID id, UUID userId);

    @Query("""
            select tr from TransferEntity tr
            where tr.outgoingTransactionId in :ids or tr.incomingTransactionId in :ids""")
    List<TransferEntity> findByTransactionIds(@Param("ids") Collection<UUID> ids);
}
