package com.lazyledger.rules;

import com.lazyledger.config.SecurityConfig;
import com.lazyledger.rules.RuleService.ApplyRulesRequest;
import com.lazyledger.rules.RuleService.ApplyRulesResult;
import com.lazyledger.rules.RuleService.CreateRuleRequest;
import com.lazyledger.rules.RuleService.ReorderRulesRequest;
import com.lazyledger.rules.RuleService.RuleResponse;
import com.lazyledger.rules.RuleService.UpdateRuleRequest;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/rules")
public class RuleController {

    private final RuleService service;

    public RuleController(RuleService service) {
        this.service = service;
    }

    @GetMapping
    public List<RuleResponse> list(@AuthenticationPrincipal Jwt jwt,
                                   @RequestParam(required = false) UUID accountId) {
        return service.list(SecurityConfig.userId(jwt), accountId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RuleResponse create(@AuthenticationPrincipal Jwt jwt, @RequestBody CreateRuleRequest request) {
        return service.create(SecurityConfig.userId(jwt), request);
    }

    @PutMapping("/order")
    public List<RuleResponse> reorder(@AuthenticationPrincipal Jwt jwt, @RequestBody ReorderRulesRequest request) {
        return service.reorder(SecurityConfig.userId(jwt), request);
    }

    @PostMapping("/apply")
    public ApplyRulesResult apply(@AuthenticationPrincipal Jwt jwt,
                                  @RequestBody(required = false) ApplyRulesRequest request) {
        return service.apply(SecurityConfig.userId(jwt), request == null ? null : request.accountId());
    }

    @PatchMapping("/{id}")
    public RuleResponse update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                               @RequestBody UpdateRuleRequest request) {
        return service.update(SecurityConfig.userId(jwt), id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        service.delete(SecurityConfig.userId(jwt), id);
    }
}
