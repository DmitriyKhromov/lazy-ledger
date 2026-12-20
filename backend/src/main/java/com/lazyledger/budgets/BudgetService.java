package com.lazyledger.budgets;

import com.lazyledger.accounts.AccountAccess;
import com.lazyledger.accounts.AccountEntity;
import com.lazyledger.accounts.ChangeLogService;
import com.lazyledger.accounts.Contour;
import com.lazyledger.categories.CategoryEntity;
import com.lazyledger.categories.CategoryRepository;
import com.lazyledger.categories.CategoryService;
import com.lazyledger.categories.CategoryType;
import com.lazyledger.common.ApiException;
import com.lazyledger.common.Fields;
import com.lazyledger.common.Money;
import com.lazyledger.common.Months;
import com.lazyledger.transactions.CategorySum;
import com.lazyledger.transactions.TransactionRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class BudgetService {

    private static final Pattern AMOUNT = Pattern.compile("\\d{1,12}(\\.\\d{1,2})?");
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    public record SetBudgetRequest(String amount) {
    }

    public record BudgetItem(UUID categoryId, String categoryName, String amount, String spent, String remaining,
                             String usedPercent, boolean overBudget) {
    }

    public record Totals(String budget, String spent, String remaining) {
    }

    public record MonthBudget(String month, List<BudgetItem> items, Totals totals) {
    }

    private final BudgetRepository budgets;
    private final CategoryRepository categories;
    private final CategoryService categoryService;
    private final TransactionRepository transactions;
    private final AccountAccess access;
    private final ChangeLogService changeLog;

    public BudgetService(BudgetRepository budgets, CategoryRepository categories, CategoryService categoryService,
                         TransactionRepository transactions, AccountAccess access, ChangeLogService changeLog) {
        this.budgets = budgets;
        this.categories = categories;
        this.categoryService = categoryService;
        this.transactions = transactions;
        this.access = access;
        this.changeLog = changeLog;
    }

    /** BUD-001. */
    public BudgetItem set(UUID userId, String monthText, UUID categoryId, SetBudgetRequest request) {
        YearMonth month = Months.parse("month", monthText);
        BigDecimal amount = parseAmount(request == null ? null : request.amount());
        CategoryEntity category = categoryService.findAccessible(userId, categoryId);
        if (category.getType() != CategoryType.EXPENSE) {
            throw ApiException.conflict("BUDGET_CATEGORY_NOT_EXPENSE", "Бюджет можно задать только для категории расходов");
        }
        Contour contour = categoryService.contourOf(category);
        if (contour.isPersonal()) {
            budgets.upsertPersonal(userId, categoryId, Months.firstDay(month), amount);
        } else {
            budgets.upsertShared(contour.accountId(), categoryId, Months.firstDay(month), amount);
        }
        BigDecimal spent = spentByCategory(userId, contour, month).getOrDefault(categoryId, BigDecimal.ZERO);
        log(userId, contour, "BUDGET_SET",
                "Бюджет «" + category.getName() + "» на " + month + ": " + Money.format(amount));
        return item(categoryId, category.getName(), amount, spent);
    }

    /** BUD-002. */
    public void delete(UUID userId, String monthText, UUID categoryId) {
        YearMonth month = Months.parse("month", monthText);
        CategoryEntity category = categoryService.findAccessible(userId, categoryId);
        Contour contour = categoryService.contourOf(category);
        if (budgets.deleteOne(contour, categoryId, Months.firstDay(month)) == 0) {
            throw ApiException.notFound();
        }
        log(userId, contour, "BUDGET_DELETED", "Удалён бюджет «" + category.getName() + "» на " + month);
    }

    /** BUD-003. */
    @Transactional(readOnly = true)
    public MonthBudget get(UUID userId, String monthText, UUID accountId) {
        YearMonth month = Months.parse("month", monthText);
        Contour contour = access.resolveContour(userId, accountId);
        Map<UUID, String> names = new HashMap<>();
        for (CategoryEntity category : categories.findInContour(contour)) {
            names.put(category.getId(), category.getName());
        }
        Map<UUID, BigDecimal> spent = spentByCategory(userId, contour, month);

        List<BudgetItem> items = budgets.findForMonth(contour, Months.firstDay(month)).stream()
                .map(b -> item(b.getCategoryId(), names.get(b.getCategoryId()), b.getAmount(),
                        spent.getOrDefault(b.getCategoryId(), BigDecimal.ZERO)))
                .sorted(Comparator.comparing(BudgetItem::categoryName, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(BudgetItem::categoryId))
                .toList();

        BigDecimal totalBudget = BigDecimal.ZERO;
        BigDecimal totalSpent = BigDecimal.ZERO;
        for (BudgetItem i : items) {
            totalBudget = totalBudget.add(new BigDecimal(i.amount()));
            totalSpent = totalSpent.add(new BigDecimal(i.spent()));
        }
        return new MonthBudget(month.toString(), items,
                new Totals(Money.format(totalBudget), Money.format(totalSpent),
                        Money.format(totalBudget.subtract(totalSpent))));
    }

    private Map<UUID, BigDecimal> spentByCategory(UUID userId, Contour contour, YearMonth month) {
        LocalDate from = Months.firstDay(month);
        LocalDate to = Months.lastDay(month);
        Map<UUID, BigDecimal> result = new HashMap<>();
        List<CategorySum> sums = contour.isPersonal()
                ? transactions.expenseByCategoryPersonal(userId, from, to)
                : transactions.expenseByCategoryAccount(contour.accountId(), from, to);
        for (CategorySum sum : sums) {
            if (sum.categoryId() != null) {
                result.put(sum.categoryId(), sum.total().negate());
            }
        }
        return result;
    }

    private void log(UUID userId, Contour contour, String action, String summary) {
        if (contour.isPersonal()) {
            return;
        }
        AccountEntity account = access.requireShared(userId, contour.accountId());
        changeLog.record(account, userId, action, summary, null, null);
    }

    private static BudgetItem item(UUID categoryId, String name, BigDecimal amount, BigDecimal spent) {
        BigDecimal percent = spent.multiply(HUNDRED).divide(amount, 2, RoundingMode.HALF_UP);
        return new BudgetItem(categoryId, name, Money.format(amount), Money.format(spent),
                Money.format(amount.subtract(spent)), Money.format(percent), spent.compareTo(amount) > 0);
    }

    private static BigDecimal parseAmount(String raw) {
        Fields f = new Fields();
        if (raw == null) {
            f.add("amount", "Поле обязательно");
        } else if (!AMOUNT.matcher(raw.trim()).matches()) {
            f.add("amount", "Сумма должна быть положительным числом не более чем с двумя знаками после точки");
        } else if (new BigDecimal(raw.trim()).signum() == 0) {
            f.add("amount", "Сумма должна быть больше нуля");
        }
        f.check();
        return new BigDecimal(raw.trim()).setScale(2, RoundingMode.UNNECESSARY);
    }
}
