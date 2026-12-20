package com.lazyledger.categories;

import com.lazyledger.categories.CategoryService.CategoryResponse;
import com.lazyledger.categories.CategoryService.CreateCategoryRequest;
import com.lazyledger.categories.CategoryService.RenameCategoryRequest;
import com.lazyledger.config.SecurityConfig;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/categories")
public class CategoryController {

    private final CategoryService service;

    public CategoryController(CategoryService service) {
        this.service = service;
    }

    @GetMapping
    public List<CategoryResponse> list(@AuthenticationPrincipal Jwt jwt,
                                       @RequestParam(required = false) CategoryType type,
                                       @RequestParam(required = false) UUID accountId) {
        return service.list(SecurityConfig.userId(jwt), type, accountId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CategoryResponse create(@AuthenticationPrincipal Jwt jwt, @RequestBody CreateCategoryRequest request) {
        return service.create(SecurityConfig.userId(jwt), request);
    }

    @PatchMapping("/{id}")
    public CategoryResponse rename(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                   @RequestBody RenameCategoryRequest request) {
        return service.rename(SecurityConfig.userId(jwt), id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        service.delete(SecurityConfig.userId(jwt), id);
    }
}
