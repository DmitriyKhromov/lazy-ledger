package com.lazyledger.transactions;

import com.fasterxml.jackson.databind.JsonNode;
import com.lazyledger.accounts.AccountAccess;
import com.lazyledger.accounts.AccountEntity;
import com.lazyledger.accounts.ChangeLogService;
import com.lazyledger.categories.CategoryEntity;
import com.lazyledger.categories.CategoryService;
import com.lazyledger.categories.CategoryType;
import com.lazyledger.common.ApiException;
import com.lazyledger.common.Fields;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class TransactionService {

    public static final int DEFAULT_PAGE_SIZE = 50;
    public static final int MAX_PAGE_SIZE = 200;
    public static final int MAX_BULK = 500;
    private static final Pattern SORT = Pattern.compile("^(bookedOn|amount|description),(asc|desc)$");

    public record Filter(UUID accountId, UUID categoryId, Boolean uncategorized, CategoryType type, Boolean transfer,
                         LocalDate from, LocalDate to, String q) {
    }

    public record TransactionPage(List<TransactionDto> content, int page, int size, long totalElements,
                                  int totalPages) {
    }

    public record SetCategoryRequest(JsonNode categoryId) {
    }

    public record CategorizeRequest(List<UUID> transactionIds, JsonNode categoryId) {
    }

    public record CategorizeResult(int updated) {
    }

    private final TransactionRepository transactions;
    private final TransferRepository transfers;
    private final CategoryService categoryService;
    private final TransactionMapper mapper;
    private final AccountAccess access;
    private final ChangeLogService changeLog;

    public TransactionService(TransactionRepository transactions, TransferRepository transfers,
                              CategoryService categoryService, TransactionMapper mapper, AccountAccess access,
                              ChangeLogService changeLog) {
        this.transactions = transactions;
        this.transfers = transfers;
        this.categoryService = categoryService;
        this.mapper = mapper;
        this.access = access;
        this.changeLog = changeLog;
    }

    /** TRX-001, NFR-006. */
    @Transactional(readOnly = true)
    public TransactionPage list(UUID userId, Filter filter, Integer page, Integer size, String sort) {
        Fields f = new Fields();
        int pageNumber = page == null ? 0 : page;
        int pageSize = size == null ? DEFAULT_PAGE_SIZE : size;
        if (pageNumber < 0) {
            f.add("page", "Номер страницы не может быть отрицательным");
        }
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            f.add("size", "Размер страницы от 1 до " + MAX_PAGE_SIZE);
        }
        String sortValue = sort == null ? "bookedOn,desc" : sort;
        Matcher matcher = SORT.matcher(sortValue);
        if (!matcher.matches()) {
            f.add("sort", "Допустимо <bookedOn|amount|description>,<asc|desc>");
        }
        if (filter.q() != null && filter.q().length() > 200) {
            f.add("q", "Максимальная длина 200 символов");
        }
        f.check();

        if (filter.categoryId() != null) {
            try {
                categoryService.findAccessible(userId, filter.categoryId());
            } catch (ApiException e) {
                if (e.status().value() == 404) {
                    return new TransactionPage(List.of(), pageNumber, pageSize, 0, 0);
                }
                throw e;
            }
        }

        Sort.Direction direction = Sort.Direction.fromString(matcher.group(2));
        Sort order = Sort.by(direction, matcher.group(1)).and(Sort.by(direction, "id"));
        Page<TransactionEntity> result = transactions.findAll(
                specification(userId, filter), PageRequest.of(pageNumber, pageSize, order));
        return new TransactionPage(mapper.toDtos(userId, result.getContent()), result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages());
    }

    /** TRX-002. */
    public TransactionDto setCategory(UUID userId, UUID id, SetCategoryRequest request) {
        UUID categoryId = parseCategoryId(request == null ? null : request.categoryId());
        TransactionEntity transaction = transactions.findAccessibleByIdIn(userId, List.of(id)).stream()
                .findFirst().orElseThrow(ApiException::notFound);
        AccountEntity account = access.requireAccessible(userId, transaction.getAccountId());
        CategoryEntity category = categoryId == null ? null
                : categoryService.findForAccount(userId, categoryId, account);
        Set<UUID> transferred = transferredIds(List.of(id));
        assign(transaction, category, transferred);
        transactions.saveAndFlush(transaction);
        logCategorize(userId, account, category, 1);
        return mapper.toDto(userId, transaction);
    }

    /** TRX-003: всё или ничего. */
    public CategorizeResult categorize(UUID userId, CategorizeRequest request) {
        UUID categoryId = parseCategoryId(request == null ? null : request.categoryId());
        Fields f = new Fields();
        List<UUID> ids = request == null ? null : request.transactionIds();
        if (ids == null || ids.isEmpty()) {
            f.add("transactionIds", "Нужно указать от 1 до " + MAX_BULK + " операций");
        } else if (ids.size() > MAX_BULK) {
            f.add("transactionIds", "Не более " + MAX_BULK + " операций за раз");
        } else if (new HashSet<>(ids).size() != ids.size()) {
            f.add("transactionIds", "Идентификаторы не должны повторяться");
        }
        f.check();

        List<TransactionEntity> found = transactions.findAccessibleByIdIn(userId, ids);
        if (found.size() != ids.size()) {
            throw ApiException.notFound();
        }
        Set<UUID> accountIds = new HashSet<>();
        boolean anyShared = false;
        boolean anyPersonal = false;
        AccountEntity sharedAccount = null;
        for (TransactionEntity transaction : found) {
            accountIds.add(transaction.getAccountId());
            AccountEntity account = access.requireAccessible(userId, transaction.getAccountId());
            if (account.isShared()) {
                anyShared = true;
                sharedAccount = account;
            } else {
                anyPersonal = true;
            }
        }
        if (anyShared && anyPersonal) {
            throw ApiException.validation("transactionIds", "Операции в одном запросе должны быть из одного контура");
        }
        if (anyShared && accountIds.size() != 1) {
            throw ApiException.validation("transactionIds", "Операции в одном запросе должны быть из одного контура");
        }
        AccountEntity contourAccount = anyShared ? sharedAccount
                : access.requireAccessible(userId, found.get(0).getAccountId());
        CategoryEntity category = categoryId == null ? null
                : categoryService.findForAccount(userId, categoryId, contourAccount);
        Set<UUID> transferred = transferredIds(ids);
        for (TransactionEntity transaction : found) {
            assign(transaction, category, transferred);
        }
        transactions.saveAllAndFlush(found);
        logCategorize(userId, contourAccount, category, found.size());
        return new CategorizeResult(found.size());
    }

    private void logCategorize(UUID userId, AccountEntity account, CategoryEntity category, int count) {
        if (!account.isShared()) {
            return;
        }
        String summary = category == null
                ? "Сброшена категория у " + count + " операций"
                : "Назначена категория «" + category.getName() + "» у " + count + " операций";
        changeLog.record(account, userId, "TRANSACTION_CATEGORIZED", summary, null, count);
    }

    private void assign(TransactionEntity transaction, CategoryEntity category, Set<UUID> transferred) {
        if (category != null) {
            if (transferred.contains(transaction.getId())) {
                throw ApiException.conflict("TRANSACTION_IS_TRANSFER",
                        "Операции-переводам нельзя назначить категорию");
            }
            boolean expense = transaction.getAmount().signum() < 0;
            if ((category.getType() == CategoryType.EXPENSE) != expense) {
                throw ApiException.conflict("CATEGORY_TYPE_MISMATCH",
                        "Тип категории не соответствует знаку суммы операции");
            }
        }
        transaction.setCategoryId(category == null ? null : category.getId());
    }

    private Set<UUID> transferredIds(List<UUID> ids) {
        Set<UUID> result = new HashSet<>();
        for (TransferEntity transfer : transfers.findByTransactionIds(ids)) {
            result.add(transfer.getOutgoingTransactionId());
            result.add(transfer.getIncomingTransactionId());
        }
        return result;
    }

    private static UUID parseCategoryId(JsonNode node) {
        if (node == null) {
            throw ApiException.validation("categoryId", "Поле обязательно (UUID или null)");
        }
        if (node.isNull()) {
            return null;
        }
        if (!node.isTextual()) {
            throw ApiException.validation("categoryId", "Ожидается UUID или null");
        }
        try {
            return UUID.fromString(node.asText());
        } catch (IllegalArgumentException e) {
            throw ApiException.validation("categoryId", "Некорректный UUID");
        }
    }

    private Specification<TransactionEntity> specification(UUID userId, Filter filter) {
        List<UUID> accessible = access.accessibleIds(userId);
        return (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (accessible.isEmpty()) {
                p.add(cb.disjunction());
            } else {
                p.add(root.get("accountId").in(accessible));
            }
            if (filter.accountId() != null) {
                p.add(cb.equal(root.get("accountId"), filter.accountId()));
            }
            if (filter.categoryId() != null) {
                p.add(cb.equal(root.get("categoryId"), filter.categoryId()));
            }
            if (Boolean.TRUE.equals(filter.uncategorized())) {
                p.add(cb.isNull(root.get("categoryId")));
                p.add(cb.not(isTransfer(root, query.subquery(Long.class), cb)));
            }
            if (filter.type() == CategoryType.INCOME) {
                p.add(cb.greaterThan(root.<BigDecimal>get("amount"), BigDecimal.ZERO));
            } else if (filter.type() == CategoryType.EXPENSE) {
                p.add(cb.lessThan(root.<BigDecimal>get("amount"), BigDecimal.ZERO));
            }
            if (filter.transfer() != null) {
                Predicate transfer = isTransfer(root, query.subquery(Long.class), cb);
                p.add(filter.transfer() ? transfer : cb.not(transfer));
            }
            if (filter.from() != null) {
                p.add(cb.greaterThanOrEqualTo(root.<LocalDate>get("bookedOn"), filter.from()));
            }
            if (filter.to() != null) {
                p.add(cb.lessThanOrEqualTo(root.<LocalDate>get("bookedOn"), filter.to()));
            }
            if (filter.q() != null && !filter.q().isBlank()) {
                String escaped = filter.q().trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
                p.add(cb.like(cb.lower(root.<String>get("description")),
                        cb.lower(cb.literal("%" + escaped + "%")), '\\'));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
    }

    private static Predicate isTransfer(Root<TransactionEntity> root, Subquery<Long> subquery,
                                        jakarta.persistence.criteria.CriteriaBuilder cb) {
        Root<TransferEntity> transfer = subquery.from(TransferEntity.class);
        subquery.select(cb.literal(1L)).where(cb.or(
                cb.equal(transfer.get("outgoingTransactionId"), root.get("id")),
                cb.equal(transfer.get("incomingTransactionId"), root.get("id"))));
        return cb.exists(subquery);
    }
}
