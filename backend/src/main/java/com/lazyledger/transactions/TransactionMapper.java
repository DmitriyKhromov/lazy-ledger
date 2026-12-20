package com.lazyledger.transactions;

import com.lazyledger.accounts.AccountEntity;
import com.lazyledger.accounts.AccountRepository;
import com.lazyledger.categories.CategoryEntity;
import com.lazyledger.categories.CategoryRepository;
import com.lazyledger.common.Money;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Преобразует операции в DTO, подставляя названия счетов и категорий и идентификатор перевода. */
@Component
public class TransactionMapper {

    private final AccountRepository accounts;
    private final CategoryRepository categories;
    private final TransferRepository transfers;

    public TransactionMapper(AccountRepository accounts, CategoryRepository categories, TransferRepository transfers) {
        this.accounts = accounts;
        this.categories = categories;
        this.transfers = transfers;
    }

    @Transactional(readOnly = true)
    public List<TransactionDto> toDtos(UUID userId, List<TransactionEntity> list) {
        if (list.isEmpty()) {
            return List.of();
        }
        Map<UUID, String> accountNames = accounts.findAccessible(userId).stream()
                .collect(Collectors.toMap(AccountEntity::getId, AccountEntity::getName));
        Map<UUID, String> categoryNames = categories.findAccessible(userId).stream()
                .collect(Collectors.toMap(CategoryEntity::getId, CategoryEntity::getName));
        List<UUID> ids = list.stream().map(TransactionEntity::getId).toList();
        Map<UUID, UUID> transferByTransaction = new HashMap<>();
        for (TransferEntity transfer : transfers.findByTransactionIds(ids)) {
            transferByTransaction.put(transfer.getOutgoingTransactionId(), transfer.getId());
            transferByTransaction.put(transfer.getIncomingTransactionId(), transfer.getId());
        }
        return list.stream()
                .map(t -> new TransactionDto(
                        t.getId(), t.getAccountId(), accountNames.get(t.getAccountId()), t.getImportId(),
                        t.getBookedOn(), Money.format(t.getAmount()), t.getDescription(), t.getCategoryId(),
                        t.getCategoryId() == null ? null : categoryNames.get(t.getCategoryId()),
                        transferByTransaction.get(t.getId())))
                .toList();
    }

    public TransactionDto toDto(UUID userId, TransactionEntity transaction) {
        return toDtos(userId, List.of(transaction)).get(0);
    }
}
