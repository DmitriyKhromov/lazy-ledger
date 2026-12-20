package com.lazyledger.transactions;

import com.lazyledger.accounts.AccountAccess;
import com.lazyledger.accounts.AccountEntity;
import com.lazyledger.common.ApiException;
import com.lazyledger.common.Fields;
import com.lazyledger.imports.ImportRepository;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class TransferService {

    public record CreateTransferRequest(UUID outgoingTransactionId, UUID incomingTransactionId) {
    }

    public record TransferDto(UUID id, TransactionDto outgoing, TransactionDto incoming) {
    }

    public record TransferSuggestion(TransactionDto outgoing, TransactionDto incoming) {
    }

    private final TransferRepository transfers;
    private final TransactionRepository transactions;
    private final TransactionMapper mapper;
    private final ImportRepository imports;
    private final AccountAccess access;

    public TransferService(TransferRepository transfers, TransactionRepository transactions,
                           TransactionMapper mapper, ImportRepository imports, AccountAccess access) {
        this.transfers = transfers;
        this.transactions = transactions;
        this.mapper = mapper;
        this.imports = imports;
        this.access = access;
    }

    @Transactional(readOnly = true)
    public List<TransferSuggestion> suggestions(UUID userId, UUID importId) {
        if (importId != null && !imports.existsAccessible(importId, userId)) {
            throw ApiException.notFound();
        }
        List<Object[]> pairs = transactions.findTransferCandidates(userId).stream()
                .filter(pair -> importId == null
                        || importId.equals(((TransactionEntity) pair[0]).getImportId())
                        || importId.equals(((TransactionEntity) pair[1]).getImportId()))
                .toList();
        List<TransactionEntity> flat = pairs.stream()
                .flatMap(pair -> java.util.stream.Stream.of((TransactionEntity) pair[0], (TransactionEntity) pair[1]))
                .toList();
        Map<UUID, TransactionDto> dtoById = mapper.toDtos(userId, flat).stream()
                .collect(Collectors.toMap(TransactionDto::id, Function.identity(), (a, b) -> a));
        return pairs.stream()
                .map(pair -> new TransferSuggestion(
                        dtoById.get(((TransactionEntity) pair[0]).getId()),
                        dtoById.get(((TransactionEntity) pair[1]).getId())))
                .toList();
    }

    /** TRF-002. */
    public TransferDto create(UUID userId, CreateTransferRequest request) {
        Fields f = new Fields();
        f.required("outgoingTransactionId", request.outgoingTransactionId());
        f.required("incomingTransactionId", request.incomingTransactionId());
        f.check();
        UUID outgoingId = request.outgoingTransactionId();
        UUID incomingId = request.incomingTransactionId();
        if (outgoingId.equals(incomingId)) {
            throw invalid("Исходящая и входящая операции должны быть разными");
        }

        Map<UUID, TransactionEntity> found = transactions.findAccessibleByIdIn(userId, List.of(outgoingId, incomingId))
                .stream().collect(Collectors.toMap(TransactionEntity::getId, Function.identity()));
        TransactionEntity outgoing = found.get(outgoingId);
        TransactionEntity incoming = found.get(incomingId);
        if (outgoing == null || incoming == null) {
            throw ApiException.notFound();
        }
        AccountEntity outgoingAccount = access.requireAccessible(userId, outgoing.getAccountId());
        AccountEntity incomingAccount = access.requireAccessible(userId, incoming.getAccountId());
        if (outgoingAccount.isShared() || incomingAccount.isShared()) {
            throw invalid("Операции общего счёта не участвуют в переводах");
        }
        if (outgoing.getAmount().signum() >= 0 || incoming.getAmount().signum() <= 0) {
            throw invalid("Исходящая операция должна быть расходом, входящая доходом");
        }
        if (outgoing.getAccountId().equals(incoming.getAccountId())) {
            throw invalid("Операции перевода должны быть на разных счетах");
        }
        if (outgoing.getAmount().compareTo(incoming.getAmount().negate()) != 0) {
            throw invalid("Суммы операций перевода должны быть противоположными");
        }
        if (!transfers.findByTransactionIds(List.of(outgoingId, incomingId)).isEmpty()) {
            throw ApiException.conflict("TRANSACTION_ALREADY_IN_TRANSFER", "Операция уже состоит в переводе");
        }

        outgoing.setCategoryId(null);
        incoming.setCategoryId(null);
        transactions.saveAllAndFlush(List.of(outgoing, incoming));
        TransferEntity saved = transfers.saveAndFlush(new TransferEntity(userId, outgoingId, incomingId));
        Map<UUID, TransactionDto> dtos = mapper.toDtos(userId, List.of(outgoing, incoming)).stream()
                .collect(Collectors.toMap(TransactionDto::id, Function.identity()));
        return new TransferDto(saved.getId(), dtos.get(outgoingId), dtos.get(incomingId));
    }

    /** TRF-003. */
    @Transactional(readOnly = true)
    public List<TransferDto> list(UUID userId) {
        List<TransferEntity> all = transfers.findByUserId(userId);
        if (all.isEmpty()) {
            return List.of();
        }
        List<UUID> ids = new java.util.ArrayList<>();
        for (TransferEntity transfer : all) {
            ids.add(transfer.getOutgoingTransactionId());
            ids.add(transfer.getIncomingTransactionId());
        }
        Map<UUID, TransactionEntity> entities = transactions.findAccessibleByIdIn(userId, ids).stream()
                .collect(Collectors.toMap(TransactionEntity::getId, Function.identity()));
        Map<UUID, TransactionDto> dtos = new HashMap<>();
        mapper.toDtos(userId, List.copyOf(entities.values())).forEach(d -> dtos.put(d.id(), d));
        return all.stream()
                .sorted(Comparator
                        .comparing((TransferEntity t) -> entities.get(t.getOutgoingTransactionId()).getBookedOn())
                        .reversed()
                        .thenComparing(TransferEntity::getId))
                .map(t -> new TransferDto(t.getId(), dtos.get(t.getOutgoingTransactionId()),
                        dtos.get(t.getIncomingTransactionId())))
                .toList();
    }

    public void delete(UUID userId, UUID id) {
        TransferEntity transfer = transfers.findByIdAndUserId(id, userId).orElseThrow(ApiException::notFound);
        transfers.delete(transfer);
    }

    private static ApiException invalid(String detail) {
        return ApiException.badRequest("INVALID_TRANSFER", detail);
    }
}
