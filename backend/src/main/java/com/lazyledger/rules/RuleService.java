package com.lazyledger.rules;

import com.lazyledger.accounts.AccountAccess;
import com.lazyledger.accounts.AccountEntity;
import com.lazyledger.accounts.AccountService;
import com.lazyledger.accounts.ChangeLogService;
import com.lazyledger.accounts.Contour;
import com.lazyledger.categories.CategoryEntity;
import com.lazyledger.categories.CategoryRepository;
import com.lazyledger.categories.CategoryService;
import com.lazyledger.categories.CategoryType;
import com.lazyledger.common.ApiException;
import com.lazyledger.common.Fields;
import com.lazyledger.transactions.TransactionRepository;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class RuleService {

    public record RuleResponse(UUID id, String pattern, UUID categoryId, String categoryName, int position,
                               UUID accountId) {
    }

    public record CreateRuleRequest(String pattern, UUID categoryId, UUID accountId) {
    }

    public record UpdateRuleRequest(String pattern, UUID categoryId) {
    }

    public record ReorderRulesRequest(List<UUID> ruleIds, UUID accountId) {
    }

    public record ApplyRulesRequest(UUID accountId) {
    }

    public record ApplyRulesResult(int categorized) {
    }

    private final RuleRepository rules;
    private final CategoryRepository categories;
    private final CategoryService categoryService;
    private final AccountService accountService;
    private final AccountAccess access;
    private final ChangeLogService changeLog;
    private final TransactionRepository transactions;

    public RuleService(RuleRepository rules, CategoryRepository categories, CategoryService categoryService,
                       AccountService accountService, AccountAccess access, ChangeLogService changeLog,
                       TransactionRepository transactions) {
        this.rules = rules;
        this.categories = categories;
        this.categoryService = categoryService;
        this.accountService = accountService;
        this.access = access;
        this.changeLog = changeLog;
        this.transactions = transactions;
    }

    /** RUL-002. */
    @Transactional(readOnly = true)
    public List<RuleResponse> list(UUID userId, UUID accountId) {
        Contour contour = access.resolveContour(userId, accountId);
        return toResponses(contour, rules.findAllOrdered(contour));
    }

    /** RUL-001: правило добавляется в конец списка. */
    public RuleResponse create(UUID userId, CreateRuleRequest request) {
        Fields f = new Fields();
        String pattern = f.text("pattern", request.pattern(), 200);
        f.required("categoryId", request.categoryId());
        f.check();
        Contour contour = access.resolveContour(userId, request.accountId());
        CategoryEntity category = categoryService.findAccessible(userId, request.categoryId());
        if (!sameContour(contour, category)) {
            throw ApiException.notFound();
        }
        RuleEntity saved = rules.saveAndFlush(new RuleEntity(contour.userId(), contour.accountId(), pattern,
                category.getId(), rules.maxPosition(contour) + 1));
        log(userId, contour, "RULE_CREATED", "Создано правило «" + pattern + "»", null);
        return new RuleResponse(saved.getId(), saved.getPattern(), category.getId(), category.getName(),
                saved.getPosition(), saved.getAccountId());
    }

    /** RUL-002. */
    public RuleResponse update(UUID userId, UUID id, UpdateRuleRequest request) {
        RuleEntity rule = findAccessible(userId, id);
        if (request.pattern() == null && request.categoryId() == null) {
            Fields f = new Fields();
            f.add("pattern", "Нужно указать pattern или categoryId");
            f.check();
        }
        if (request.pattern() != null) {
            Fields f = new Fields();
            rule.setPattern(f.text("pattern", request.pattern(), 200));
            f.check();
        }
        if (request.categoryId() != null) {
            CategoryEntity category = categoryService.findAccessible(userId, request.categoryId());
            if (!sameContour(contourOf(rule), category)) {
                throw ApiException.notFound();
            }
            rule.setCategoryId(category.getId());
        }
        rules.saveAndFlush(rule);
        log(userId, contourOf(rule), "RULE_UPDATED", "Изменено правило «" + rule.getPattern() + "»", null);
        return toResponses(contourOf(rule), List.of(rule)).get(0);
    }

    /** RUL-002: после удаления позиции остальных пересчитываются без пропусков. */
    public void delete(UUID userId, UUID id) {
        RuleEntity rule = findAccessible(userId, id);
        Contour contour = contourOf(rule);
        int position = rule.getPosition();
        String pattern = rule.getPattern();
        rules.deleteByRuleId(id);
        rules.bumpAfter(contour, position);
        rules.settleBumped(contour);
        log(userId, contour, "RULE_DELETED", "Удалено правило «" + pattern + "»", null);
    }

    /** RUL-003. */
    public List<RuleResponse> reorder(UUID userId, ReorderRulesRequest request) {
        Fields f = new Fields();
        f.required("ruleIds", request.ruleIds());
        f.check();
        Contour contour = access.resolveContour(userId, request.accountId());

        List<RuleEntity> existing = rules.findAllOrdered(contour);
        Set<UUID> requested = new HashSet<>(request.ruleIds());
        Set<UUID> known = existing.stream().map(RuleEntity::getId).collect(Collectors.toSet());
        if (requested.size() != request.ruleIds().size() || !requested.equals(known)) {
            throw ApiException.badRequest("INVALID_RULE_ORDER",
                    "Список должен содержать все правила пользователя ровно по одному разу");
        }
        rules.bumpPositions(contour);
        existing = rules.findAllOrdered(contour);
        Map<UUID, RuleEntity> byId = existing.stream().collect(Collectors.toMap(RuleEntity::getId, Function.identity()));
        int position = 1;
        for (UUID ruleId : request.ruleIds()) {
            byId.get(ruleId).setPosition(position++);
        }
        rules.saveAllAndFlush(existing);
        log(userId, contour, "RULES_REORDERED", "Изменён порядок правил", null);
        return toResponses(contour, rules.findAllOrdered(contour));
    }

    /**
     * RUL-005. Без accountId — личные правила ко всем личным счетам. accountId личного счёта — личные правила
     * только к этому счёту. accountId общего счёта — правила этого счёта.
     */
    public ApplyRulesResult apply(UUID userId, UUID accountId) {
        Contour contour;
        List<UUID> accountIds;
        AccountEntity shared = null;
        if (accountId == null) {
            contour = Contour.personal(userId);
            accountIds = access.personalIds(userId);
        } else {
            AccountEntity account = accountService.find(userId, accountId);
            if (account.isShared()) {
                contour = Contour.shared(accountId);
                accountIds = List.of(accountId);
                shared = account;
            } else {
                contour = Contour.personal(userId);
                accountIds = List.of(accountId);
            }
        }
        if (accountIds.isEmpty()) {
            return new ApplyRulesResult(0);
        }
        Map<UUID, CategoryEntity> categoryById = categories.findInContour(contour).stream()
                .collect(Collectors.toMap(CategoryEntity::getId, Function.identity()));
        int total = 0;
        for (RuleEntity rule : rules.findAllOrdered(contour)) {
            CategoryEntity category = categoryById.get(rule.getCategoryId());
            String pattern = escapeLike(rule.getPattern());
            total += category.getType() == CategoryType.INCOME
                    ? transactions.applyIncomeRule(accountIds, pattern, category.getId())
                    : transactions.applyExpenseRule(accountIds, pattern, category.getId());
        }
        if (shared != null) {
            changeLog.record(shared, userId, "RULES_APPLIED", "Правила разнесли " + total + " операций", null, total);
        }
        return new ApplyRulesResult(total);
    }

    /**
     * RUL-004. Применяет правила контура счёта к операциям только что созданного импорта.
     */
    public int applyToImport(AccountEntity account, UUID userId, UUID importId) {
        Contour contour = account.isShared() ? Contour.shared(account.getId()) : Contour.personal(userId);
        List<RuleEntity> ordered = rules.findAllOrdered(contour);
        if (ordered.isEmpty()) {
            return 0;
        }
        Map<UUID, CategoryEntity> categoryById = categories.findInContour(contour).stream()
                .collect(Collectors.toMap(CategoryEntity::getId, Function.identity()));
        int total = 0;
        for (RuleEntity rule : ordered) {
            CategoryEntity category = categoryById.get(rule.getCategoryId());
            String pattern = escapeLike(rule.getPattern());
            total += category.getType() == CategoryType.INCOME
                    ? transactions.applyIncomeRuleToImport(importId, pattern, category.getId())
                    : transactions.applyExpenseRuleToImport(importId, pattern, category.getId());
        }
        return total;
    }

    static String escapeLike(String raw) {
        return raw.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private RuleEntity findAccessible(UUID userId, UUID id) {
        RuleEntity rule = rules.findById(id).orElseThrow(ApiException::notFound);
        if (rule.getAccountId() == null) {
            if (!userId.equals(rule.getUserId())) {
                throw ApiException.notFound();
            }
        } else if (!access.isMember(userId, rule.getAccountId())) {
            throw ApiException.notFound();
        }
        return rule;
    }

    private static Contour contourOf(RuleEntity rule) {
        return rule.getAccountId() == null ? Contour.personal(rule.getUserId()) : Contour.shared(rule.getAccountId());
    }

    private static boolean sameContour(Contour contour, CategoryEntity category) {
        if (contour.isPersonal()) {
            return category.getAccountId() == null && contour.userId().equals(category.getUserId());
        }
        return contour.accountId().equals(category.getAccountId());
    }

    private void log(UUID userId, Contour contour, String action, String summary, Integer affected) {
        if (contour.isPersonal()) {
            return;
        }
        AccountEntity account = access.requireShared(userId, contour.accountId());
        changeLog.record(account, userId, action, summary, null, affected);
    }

    private List<RuleResponse> toResponses(Contour contour, List<RuleEntity> list) {
        Map<UUID, String> names = categories.findInContour(contour).stream()
                .collect(Collectors.toMap(CategoryEntity::getId, CategoryEntity::getName));
        return list.stream()
                .map(r -> new RuleResponse(r.getId(), r.getPattern(), r.getCategoryId(),
                        names.get(r.getCategoryId()), r.getPosition(), r.getAccountId()))
                .toList();
    }
}
