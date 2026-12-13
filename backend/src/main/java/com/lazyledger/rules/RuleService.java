package com.lazyledger.rules;

import com.lazyledger.accounts.AccountService;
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

    public record RuleResponse(UUID id, String pattern, UUID categoryId, String categoryName, int position) {
    }

    public record CreateRuleRequest(String pattern, UUID categoryId) {
    }

    public record UpdateRuleRequest(String pattern, UUID categoryId) {
    }

    public record ReorderRulesRequest(List<UUID> ruleIds) {
    }

    public record ApplyRulesRequest(UUID accountId) {
    }

    public record ApplyRulesResult(int categorized) {
    }

    private final RuleRepository rules;
    private final CategoryRepository categories;
    private final CategoryService categoryService;
    private final AccountService accountService;
    private final TransactionRepository transactions;

    public RuleService(RuleRepository rules, CategoryRepository categories, CategoryService categoryService,
                       AccountService accountService, TransactionRepository transactions) {
        this.rules = rules;
        this.categories = categories;
        this.categoryService = categoryService;
        this.accountService = accountService;
        this.transactions = transactions;
    }

    /** RUL-002. */
    @Transactional(readOnly = true)
    public List<RuleResponse> list(UUID userId) {
        return toResponses(userId, rules.findAllOrdered(userId));
    }

    /** RUL-001: правило добавляется в конец списка. */
    public RuleResponse create(UUID userId, CreateRuleRequest request) {
        Fields f = new Fields();
        String pattern = f.text("pattern", request.pattern(), 200);
        f.required("categoryId", request.categoryId());
        f.check();
        CategoryEntity category = categoryService.find(userId, request.categoryId());
        RuleEntity saved = rules.saveAndFlush(
                new RuleEntity(userId, pattern, category.getId(), rules.maxPosition(userId) + 1));
        return new RuleResponse(saved.getId(), saved.getPattern(), category.getId(), category.getName(),
                saved.getPosition());
    }

    /** RUL-002. */
    public RuleResponse update(UUID userId, UUID id, UpdateRuleRequest request) {
        RuleEntity rule = rules.findByIdAndUserId(id, userId).orElseThrow(ApiException::notFound);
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
            rule.setCategoryId(categoryService.find(userId, request.categoryId()).getId());
        }
        rules.saveAndFlush(rule);
        return toResponses(userId, List.of(rule)).get(0);
    }

    /** RUL-002: после удаления позиции остальных пересчитываются без пропусков. */
    public void delete(UUID userId, UUID id) {
        RuleEntity rule = rules.findByIdAndUserId(id, userId).orElseThrow(ApiException::notFound);
        int position = rule.getPosition();
        rules.deleteOwned(id, userId);
        rules.shiftAfter(userId, position);
    }

    /** RUL-003. */
    public List<RuleResponse> reorder(UUID userId, ReorderRulesRequest request) {
        Fields f = new Fields();
        f.required("ruleIds", request.ruleIds());
        f.check();

        List<RuleEntity> existing = rules.findAllOrdered(userId);
        Set<UUID> requested = new HashSet<>(request.ruleIds());
        Set<UUID> known = existing.stream().map(RuleEntity::getId).collect(Collectors.toSet());
        if (requested.size() != request.ruleIds().size() || !requested.equals(known)) {
            throw ApiException.badRequest("INVALID_RULE_ORDER",
                    "Список должен содержать все правила пользователя ровно по одному разу");
        }
        Map<UUID, RuleEntity> byId = existing.stream().collect(Collectors.toMap(RuleEntity::getId, Function.identity()));
        int position = 1;
        for (UUID ruleId : request.ruleIds()) {
            byId.get(ruleId).setPosition(position++);
        }
        rules.saveAllAndFlush(existing);
        return toResponses(userId, rules.findAllOrdered(userId));
    }

    /**
     * RUL-005. Правила применяются по порядку приоритета к неразнесённым операциям, не являющимся
     * переводами; уже назначенные категории не меняются. Так как каждый шаг трогает только операции
     * без категории, операция получает категорию первого подходящего правила с совместимым типом.
     */
    public ApplyRulesResult apply(UUID userId, UUID accountId) {
        List<UUID> accountIds = accountId == null
                ? accountService.listIds(userId)
                : List.of(accountService.find(userId, accountId).getId());
        if (accountIds.isEmpty()) {
            return new ApplyRulesResult(0);
        }
        Map<UUID, CategoryEntity> categoryById = categories.findByUserId(userId).stream()
                .collect(Collectors.toMap(CategoryEntity::getId, Function.identity()));
        int total = 0;
        for (RuleEntity rule : rules.findAllOrdered(userId)) {
            CategoryEntity category = categoryById.get(rule.getCategoryId());
            String pattern = escapeLike(rule.getPattern());
            total += category.getType() == CategoryType.INCOME
                    ? transactions.applyIncomeRule(userId, accountIds, pattern, category.getId())
                    : transactions.applyExpenseRule(userId, accountIds, pattern, category.getId());
        }
        return new ApplyRulesResult(total);
    }

    /**
     * RUL-004. Применяет правила к операциям только что созданного импорта (остальные операции не затрагиваются).
     * Возвращает число операций, получивших категорию.
     */
    public int applyToImport(UUID userId, UUID importId) {
        List<RuleEntity> ordered = rules.findAllOrdered(userId);
        if (ordered.isEmpty()) {
            return 0;
        }
        Map<UUID, CategoryEntity> categoryById = categories.findByUserId(userId).stream()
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

    private List<RuleResponse> toResponses(UUID userId, List<RuleEntity> list) {
        Map<UUID, String> names = categories.findByUserId(userId).stream()
                .collect(Collectors.toMap(CategoryEntity::getId, CategoryEntity::getName));
        return list.stream()
                .map(r -> new RuleResponse(r.getId(), r.getPattern(), r.getCategoryId(),
                        names.get(r.getCategoryId()), r.getPosition()))
                .toList();
    }
}
