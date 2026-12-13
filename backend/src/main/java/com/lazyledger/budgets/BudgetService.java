package com.lazyledger.budgets;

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

    public BudgetService(BudgetRepository budgets, CategoryRepository categories, CategoryService categoryService,
                         TransactionRepository transactions) {
        this.budgets = budgets;
        this.categories = categories;
        this.categoryService = categoryService;
        this.transactions = transactions;
    }

    /** BUD-001. */
    public BudgetItem set(UUID userId, String monthText, UUID categoryId, SetBudgetRequest request) {
        YearMonth month = Months.parse("month", monthText);
        BigDecimal amount = parseAmount(request == null ? null : request.amount());
        CategoryEntity category = categoryService.find(userId, categoryId);
        if (category.getType() != CategoryType.EXPENSE) {
            throw ApiException.conflict("BUDGET_CATEGORY_NOT_EXPENSE", "Бюджет можно задать только для категории расходов");
        }
        budgets.upsert(userId, categoryId, Months.firstDay(month), amount);
        BigDecimal spent = spentByCategory(userId, month).getOrDefault(categoryId, BigDecimal.ZERO);
        return item(categoryId, category.getName(), amount, spent);
    }

    /** BUD-002. */
    public void delete(UUID userId, String monthText, UUID categoryId) {
        YearMonth month = Months.parse("month", monthText);
        if (budgets.deleteOne(userId, categoryId, Months.firstDay(month)) == 0) {
            throw ApiException.notFound();
        }
    }

    /** BUD-003. */
    @Transactional(readOnly = true)
    public MonthBudget get(UUID userId, String monthText) {
        YearMonth month = Months.parse("month", monthText);
        Map<UUID, String> names = new HashMap<>();
        for (CategoryEntity category : categories.findByUserId(userId)) {
            names.put(category.getId(), category.getName());
        }
        Map<UUID, BigDecimal> spent = spentByCategory(userId, month);

        List<BudgetItem> items = budgets.findForMonth(userId, Months.firstDay(month)).stream()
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

    /** Факт расходов месяца по категориям (модули отрицательных сумм, без переводов). */
    private Map<UUID, BigDecimal> spentByCategory(UUID userId, YearMonth month) {
        LocalDate from = Months.firstDay(month);
        LocalDate to = Months.lastDay(month);
        Map<UUID, BigDecimal> result = new HashMap<>();
        for (CategorySum sum : transactions.expenseByCategory(userId, from, to)) {
            if (sum.categoryId() != null) {
                result.put(sum.categoryId(), sum.total().negate());
            }
        }
        return result;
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
