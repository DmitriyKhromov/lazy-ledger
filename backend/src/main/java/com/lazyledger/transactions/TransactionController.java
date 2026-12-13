package com.lazyledger.transactions;

import com.lazyledger.categories.CategoryType;
import com.lazyledger.config.SecurityConfig;
import com.lazyledger.transactions.TransactionService.CategorizeRequest;
import com.lazyledger.transactions.TransactionService.CategorizeResult;
import com.lazyledger.transactions.TransactionService.Filter;
import com.lazyledger.transactions.TransactionService.SetCategoryRequest;
import com.lazyledger.transactions.TransactionService.TransactionPage;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/transactions")
public class TransactionController {

    private final TransactionService service;

    public TransactionController(TransactionService service) {
        this.service = service;
    }

    @GetMapping
    public TransactionPage list(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) UUID accountId,
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) Boolean uncategorized,
            @RequestParam(required = false) CategoryType type,
            @RequestParam(required = false) Boolean transfer,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort) {
        Filter filter = new Filter(accountId, categoryId, uncategorized, type, transfer, from, to, q);
        return service.list(SecurityConfig.userId(jwt), filter, page, size, sort);
    }

    /** Должен быть объявлен раньше {@code /{id}}, но Spring выбирает литеральный путь автоматически. */
    @PostMapping("/categorize")
    public CategorizeResult categorize(@AuthenticationPrincipal Jwt jwt, @RequestBody CategorizeRequest request) {
        return service.categorize(SecurityConfig.userId(jwt), request);
    }

    @PatchMapping("/{id}")
    public TransactionDto setCategory(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                      @RequestBody SetCategoryRequest request) {
        return service.setCategory(SecurityConfig.userId(jwt), id, request);
    }
}
