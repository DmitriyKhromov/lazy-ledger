package com.lazyledger.reports;

import com.lazyledger.accounts.AccountAccess;
import com.lazyledger.accounts.Contour;
import com.lazyledger.budgets.BudgetEntity;
import com.lazyledger.budgets.BudgetRepository;
import com.lazyledger.categories.CategoryEntity;
import com.lazyledger.categories.CategoryRepository;
import com.lazyledger.common.Money;
import com.lazyledger.common.Months;
import com.lazyledger.transactions.CategorySum;
import com.lazyledger.transactions.TransactionRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class ReportService {

    public static final String UNCATEGORIZED = "Без категории";
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    public record CategoryBreakdownItem(UUID categoryId, String categoryName, String amount, String sharePercent,
                                        long transactionCount) {
    }

    public record ExpenseBreakdownItem(UUID categoryId, String categoryName, String amount, String sharePercent,
                                       long transactionCount, String budget, String remaining, boolean overBudget) {
    }

    public record MonthlyReport(String month, String income, String expense, String net, String budgetTotal,
                                long uncategorizedCount, List<CategoryBreakdownItem> incomeByCategory,
                                List<ExpenseBreakdownItem> expenseByCategory) {
    }

    private record Line(UUID categoryId, String name, BigDecimal amount, long count) {
        boolean uncategorized() {
            return categoryId == null;
        }
    }

    private static final Comparator<Line> ORDER = Comparator
            .comparing(Line::amount, Comparator.reverseOrder())
            .thenComparing(Line::uncategorized)
            .thenComparing(Line::name, String.CASE_INSENSITIVE_ORDER);

    private final TransactionRepository transactions;
    private final CategoryRepository categories;
    private final BudgetRepository budgets;
    private final AccountAccess access;

    public ReportService(TransactionRepository transactions, CategoryRepository categories,
                         BudgetRepository budgets, AccountAccess access) {
        this.transactions = transactions;
        this.categories = categories;
        this.budgets = budgets;
        this.access = access;
    }

    public MonthlyReport monthly(UUID userId, String monthText, UUID accountId) {
        YearMonth month = Months.parse("month", monthText);
        LocalDate from = Months.firstDay(month);
        LocalDate to = Months.lastDay(month);
        Contour contour = access.resolveContour(userId, accountId);

        Map<UUID, String> names = new HashMap<>();
        for (CategoryEntity category : categories.findInContour(contour)) {
            names.put(category.getId(), category.getName());
        }
        Map<UUID, BigDecimal> budgetByCategory = new HashMap<>();
        BigDecimal budgetTotal = BigDecimal.ZERO;
        for (BudgetEntity budget : budgets.findForMonth(contour, from)) {
            budgetByCategory.put(budget.getCategoryId(), budget.getAmount());
            budgetTotal = budgetTotal.add(budget.getAmount());
        }

        List<CategorySum> incomeSums = contour.isPersonal()
                ? transactions.incomeByCategoryPersonal(userId, from, to)
                : transactions.incomeByCategoryAccount(contour.accountId(), from, to);
        List<CategorySum> expenseSums = contour.isPersonal()
                ? transactions.expenseByCategoryPersonal(userId, from, to)
                : transactions.expenseByCategoryAccount(contour.accountId(), from, to);

        List<Line> incomeLines = new ArrayList<>();
        long uncategorized = 0;
        BigDecimal income = BigDecimal.ZERO;
        for (CategorySum sum : incomeSums) {
            incomeLines.add(new Line(sum.categoryId(), name(names, sum.categoryId()), sum.total(), sum.count()));
            income = income.add(sum.total());
            uncategorized += sum.categoryId() == null ? sum.count() : 0;
        }

        Map<UUID, Line> expenseLines = new HashMap<>();
        List<Line> uncategorizedExpense = new ArrayList<>();
        BigDecimal expense = BigDecimal.ZERO;
        for (CategorySum sum : expenseSums) {
            Line line = new Line(sum.categoryId(), name(names, sum.categoryId()), sum.total().negate(), sum.count());
            expense = expense.add(line.amount());
            if (sum.categoryId() == null) {
                uncategorizedExpense.add(line);
                uncategorized += sum.count();
            } else {
                expenseLines.put(sum.categoryId(), line);
            }
        }
        for (UUID categoryId : budgetByCategory.keySet()) {
            expenseLines.computeIfAbsent(categoryId,
                    id -> new Line(id, name(names, id), BigDecimal.ZERO.setScale(2), 0));
        }
        List<Line> allExpense = new ArrayList<>(expenseLines.values());
        allExpense.addAll(uncategorizedExpense);

        incomeLines.sort(ORDER);
        allExpense.sort(ORDER);

        List<CategoryBreakdownItem> incomeItems = new ArrayList<>();
        for (Line line : incomeLines) {
            incomeItems.add(new CategoryBreakdownItem(line.categoryId(), line.name(), Money.format(line.amount()),
                    share(line.amount(), income), line.count()));
        }
        List<ExpenseBreakdownItem> expenseItems = new ArrayList<>();
        for (Line line : allExpense) {
            BigDecimal budget = line.categoryId() == null ? null : budgetByCategory.get(line.categoryId());
            expenseItems.add(new ExpenseBreakdownItem(line.categoryId(), line.name(), Money.format(line.amount()),
                    share(line.amount(), expense), line.count(),
                    Money.format(budget),
                    budget == null ? null : Money.format(budget.subtract(line.amount())),
                    budget != null && line.amount().compareTo(budget) > 0));
        }

        return new MonthlyReport(month.toString(), Money.format(income), Money.format(expense),
                Money.format(income.subtract(expense)), Money.format(budgetTotal), uncategorized, incomeItems,
                expenseItems);
    }

    private static String name(Map<UUID, String> names, UUID categoryId) {
        return categoryId == null ? UNCATEGORIZED : names.get(categoryId);
    }

    private static String share(BigDecimal amount, BigDecimal total) {
        if (total.signum() == 0) {
            return Money.format(BigDecimal.ZERO);
        }
        return Money.format(amount.multiply(HUNDRED).divide(total, 2, RoundingMode.HALF_UP));
    }
}
