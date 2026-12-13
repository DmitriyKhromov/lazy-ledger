package com.lazyledger.categories;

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

    public record CategoryResponse(UUID id, String name, CategoryType type) {
    }

    public record CreateCategoryRequest(String name, CategoryType type) {
    }

    public record RenameCategoryRequest(String name) {
    }

    private final CategoryRepository categories;

    public CategoryService(CategoryRepository categories) {
        this.categories = categories;
    }

    /** CAT-002: доходы раньше расходов, затем по имени без учёта регистра. */
    @Transactional(readOnly = true)
    public List<CategoryResponse> list(UUID userId, CategoryType type) {
        List<CategoryEntity> found = type == null
                ? categories.findByUserId(userId)
                : categories.findByUserIdAndType(userId, type);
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
        if (categories.existsByName(userId, name)) {
            throw nameTaken();
        }
        return toResponse(categories.saveAndFlush(new CategoryEntity(userId, name, request.type())));
    }

    /** CAT-003. */
    public CategoryResponse rename(UUID userId, UUID id, RenameCategoryRequest request) {
        CategoryEntity category = find(userId, id);
        Fields f = new Fields();
        String name = f.text("name", request.name(), 100);
        f.check();
        if (categories.existsByNameExcluding(userId, name, id)) {
            throw nameTaken();
        }
        category.setName(name);
        return toResponse(categories.saveAndFlush(category));
    }

    /** CAT-004. */
    public void delete(UUID userId, UUID id) {
        find(userId, id);
        categories.deleteOwned(id, userId);
    }

    /** Категория пользователя или 404; используется и другими модулями. */
    @Transactional(readOnly = true)
    public CategoryEntity find(UUID userId, UUID id) {
        return categories.findByIdAndUserId(id, userId).orElseThrow(ApiException::notFound);
    }

    private static ApiException nameTaken() {
        return ApiException.conflict("CATEGORY_NAME_TAKEN", "Категория с таким названием уже существует");
    }

    private static CategoryResponse toResponse(CategoryEntity c) {
        return new CategoryResponse(c.getId(), c.getName(), c.getType());
    }
}
