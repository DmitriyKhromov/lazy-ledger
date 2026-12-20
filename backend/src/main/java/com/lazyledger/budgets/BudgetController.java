package com.lazyledger.budgets;

import com.lazyledger.budgets.BudgetService.BudgetItem;
import com.lazyledger.budgets.BudgetService.MonthBudget;
import com.lazyledger.budgets.BudgetService.SetBudgetRequest;
import com.lazyledger.config.SecurityConfig;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/budgets")
public class BudgetController {

    private final BudgetService service;

    public BudgetController(BudgetService service) {
        this.service = service;
    }

    @GetMapping("/{month}")
    public MonthBudget get(@AuthenticationPrincipal Jwt jwt, @PathVariable String month,
                           @RequestParam(required = false) UUID accountId) {
        return service.get(SecurityConfig.userId(jwt), month, accountId);
    }

    @PutMapping("/{month}/{categoryId}")
    public BudgetItem set(@AuthenticationPrincipal Jwt jwt, @PathVariable String month,
                          @PathVariable UUID categoryId, @RequestBody SetBudgetRequest request) {
        return service.set(SecurityConfig.userId(jwt), month, categoryId, request);
    }

    @DeleteMapping("/{month}/{categoryId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable String month, @PathVariable UUID categoryId) {
        service.delete(SecurityConfig.userId(jwt), month, categoryId);
    }
}
