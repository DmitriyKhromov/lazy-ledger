package com.lazyledger.categories;

import com.lazyledger.accounts.AccountAccess;
import com.lazyledger.accounts.AccountEntity;
import com.lazyledger.accounts.ChangeLogService;
import com.lazyledger.accounts.Contour;
import com.lazyledger.common.ApiException;
import com.lazyledger.common.Fields;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class CategoryService {

    public record CategoryResponse(UUID id, String name, CategoryType type, UUID accountId) {
    }

    public record CreateCategoryRequest(String name, CategoryType type, UUID accountId) {
    }

    public record RenameCategoryRequest(String name) {
    }

    private final CategoryRepository categories;
    private final AccountAccess access;
    private final ChangeLogService changeLog;

    public CategoryService(CategoryRepository categories, AccountAccess access, ChangeLogService changeLog) {
        this.categories = categories;
        this.access = access;
        this.changeLog = changeLog;
    }

    /** CAT-002: доходы раньше расходов, затем по имени без учёта регистра. */
    @Transactional(readOnly = true)
    public List<CategoryResponse> list(UUID userId, CategoryType type, UUID accountId) {
        Contour contour = access.resolveContour(userId, accountId);
        List<CategoryEntity> found = type == null
                ? categories.findInContour(contour)
                : categories.findInContourAndType(contour, type);
        return found.stream()
                .sorted(Comparator.comparing(CategoryEntity::getType)
                        .thenComparing(CategoryEntity::getName, String.CASE_INSENSITIVE_ORDER))
                .map(CategoryService::toResponse)
                .toList();
    }

    /** CAT-001. */
    public CategoryResponse create(UUID userId, CreateCategoryRequest request) {
        Fields f = new Fields();
        String name = f.text("name", request.name(), 100);
        f.required("type", request.type());
        f.check();
        Contour contour = access.resolveContour(userId, request.accountId());
        if (categories.existsByName(contour, name)) {
            throw nameTaken();
        }
        CategoryEntity saved = categories.saveAndFlush(
                new CategoryEntity(contour.userId(), contour.accountId(), name, request.type()));
        log(userId, saved, "CATEGORY_CREATED", "Создана категория «" + name + "»");
        return toResponse(saved);
    }

    /** CAT-003. */
    public CategoryResponse rename(UUID userId, UUID id, RenameCategoryRequest request) {
        CategoryEntity category = findAccessible(userId, id);
        Fields f = new Fields();
        String name = f.text("name", request.name(), 100);
        f.check();
        Contour contour = contourOf(category);
        if (categories.existsByNameExcluding(contour, name, id)) {
            throw nameTaken();
        }
        category.setName(name);
        CategoryEntity saved = categories.saveAndFlush(category);
        log(userId, saved, "CATEGORY_RENAMED", "Категория переименована в «" + name + "»");
        return toResponse(saved);
    }

    /** CAT-004. */
    public void delete(UUID userId, UUID id) {
        CategoryEntity category = findAccessible(userId, id);
        String name = category.getName();
        categories.deleteByCategoryId(id);
        log(userId, category, "CATEGORY_DELETED", "Удалена категория «" + name + "»");
    }

    /** Категория, доступная пользователю, или 404. */
    @Transactional(readOnly = true)
    public CategoryEntity findAccessible(UUID userId, UUID id) {
        CategoryEntity category = categories.findById(id).orElseThrow(ApiException::notFound);
        if (!canAccess(userId, category)) {
            throw ApiException.notFound();
        }
        return category;
    }

    /** Категория того же контура, что и счёт операции. */
    @Transactional(readOnly = true)
    public CategoryEntity findForAccount(UUID userId, UUID categoryId, AccountEntity account) {
        CategoryEntity category = findAccessible(userId, categoryId);
        if (account.isShared()) {
            if (!account.getId().equals(category.getAccountId())) {
                throw ApiException.notFound();
            }
        } else if (category.getAccountId() != null || !userId.equals(category.getUserId())) {
            throw ApiException.notFound();
        }
        return category;
    }

    public boolean canAccess(UUID userId, CategoryEntity category) {
        if (category.getAccountId() == null) {
            return userId.equals(category.getUserId());
        }
        return access.isMember(userId, category.getAccountId());
    }

    public Contour contourOf(CategoryEntity category) {
        return category.getAccountId() == null
                ? Contour.personal(category.getUserId())
                : Contour.shared(category.getAccountId());
    }

    private void log(UUID userId, CategoryEntity category, String action, String summary) {
        if (category.getAccountId() == null) {
            return;
        }
        AccountEntity account = access.requireShared(userId, category.getAccountId());
        changeLog.record(account, userId, action, summary, null, null);
    }

    private static ApiException nameTaken() {
        return ApiException.conflict("CATEGORY_NAME_TAKEN", "Категория с таким названием уже существует");
    }

    private static CategoryResponse toResponse(CategoryEntity c) {
        return new CategoryResponse(c.getId(), c.getName(), c.getType(), c.getAccountId());
    }
}
