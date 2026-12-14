package com.lazyledger.transactions;

import com.lazyledger.config.SecurityConfig;
import com.lazyledger.transactions.TransferService.CreateTransferRequest;
import com.lazyledger.transactions.TransferService.TransferDto;
import com.lazyledger.transactions.TransferService.TransferSuggestion;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/transfers")
public class TransferController {

    private final TransferService service;

    public TransferController(TransferService service) {
        this.service = service;
    }

    @GetMapping
    public List<TransferDto> list(@AuthenticationPrincipal Jwt jwt) {
        return service.list(SecurityConfig.userId(jwt));
    }

    @GetMapping("/suggestions")
    public List<TransferSuggestion> suggestions(@AuthenticationPrincipal Jwt jwt,
                                                @RequestParam(required = false) UUID importId) {
        return service.suggestions(SecurityConfig.userId(jwt), importId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TransferDto create(@AuthenticationPrincipal Jwt jwt, @RequestBody CreateTransferRequest request) {
        return service.create(SecurityConfig.userId(jwt), request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        service.delete(SecurityConfig.userId(jwt), id);
    }
}
