package com.lazyledger.accounts;

import com.lazyledger.common.ApiException;
import com.lazyledger.common.Fields;
import com.lazyledger.transactions.AccountCount;
import com.lazyledger.transactions.TransactionRepository;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class AccountService {

    public record AccountResponse(UUID id, String name, long transactionCount, Instant createdAt) {
    }

    public record NameRequest(String name) {
    }

    private final AccountRepository accounts;
    private final TransactionRepository transactions;

    public AccountService(AccountRepository accounts, TransactionRepository transactions) {
        this.accounts = accounts;
        this.transactions = transactions;
    }

    /** ACC-002. */
    @Transactional(readOnly = true)
    public List<AccountResponse> list(UUID userId) {
        Map<UUID, Long> counts = transactions.countByAccount(userId).stream()
                .collect(Collectors.toMap(AccountCount::accountId, AccountCount::count, Long::sum, java.util.HashMap::new));
        return accounts.findByUserId(userId).stream()
                .sorted(Comparator.comparing(AccountEntity::getName, String.CASE_INSENSITIVE_ORDER))
                .map(a -> toResponse(a, counts.getOrDefault(a.getId(), 0L)))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<UUID> listIds(UUID userId) {
        return accounts.findIdsByUserId(userId);
    }

    @Transactional(readOnly = true)
    public AccountResponse get(UUID userId, UUID id) {
        AccountEntity account = find(userId, id);
        return toResponse(account, transactions.countByAccountId(id));
    }

    /** ACC-001. */
    public AccountResponse create(UUID userId, NameRequest request) {
        String name = validName(request);
        if (accounts.existsByName(userId, name)) {
            throw nameTaken();
        }
        AccountEntity saved = accounts.saveAndFlush(new AccountEntity(userId, name));
        return toResponse(saved, 0);
    }

    /** ACC-003. */
    public AccountResponse rename(UUID userId, UUID id, NameRequest request) {
        AccountEntity account = find(userId, id);
        String name = validName(request);
        if (accounts.existsByNameExcluding(userId, name, id)) {
            throw nameTaken();
        }
        account.setName(name);
        accounts.saveAndFlush(account);
        return toResponse(account, transactions.countByAccountId(id));
    }

    /** ACC-004. */
    public void delete(UUID userId, UUID id) {
        find(userId, id);
        accounts.deleteOwned(id, userId);
    }

    /** Счёт пользователя или 404; используется и другими модулями. */
    @Transactional(readOnly = true)
    public AccountEntity find(UUID userId, UUID id) {
        return accounts.findByIdAndUserId(id, userId).orElseThrow(ApiException::notFound);
    }

    /** Счёт пользователя с блокировкой строки до конца транзакции (импорт, IMP-007) или 404. */
    public AccountEntity findForUpdate(UUID userId, UUID id) {
        return accounts.findForUpdate(id, userId).orElseThrow(ApiException::notFound);
    }

    private static String validName(NameRequest request) {
        Fields f = new Fields();
        String name = f.text("name", request.name(), 100);
        f.check();
        return name;
    }

    private static ApiException nameTaken() {
        return ApiException.conflict("ACCOUNT_NAME_TAKEN", "Счёт с таким названием уже существует");
    }

    private static AccountResponse toResponse(AccountEntity a, long count) {
        return new AccountResponse(a.getId(), a.getName(), count, a.getCreatedAt());
    }
}
