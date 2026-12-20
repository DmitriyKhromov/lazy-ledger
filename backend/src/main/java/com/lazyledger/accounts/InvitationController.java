package com.lazyledger.accounts;

import com.lazyledger.accounts.AccountService.AccountResponse;
import com.lazyledger.accounts.AccountService.InvitationResponse;
import com.lazyledger.config.SecurityConfig;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/invitations")
public class InvitationController {

    private final AccountService service;

    public InvitationController(AccountService service) {
        this.service = service;
    }

    @GetMapping
    public List<InvitationResponse> list(@AuthenticationPrincipal Jwt jwt) {
        return service.incoming(SecurityConfig.userId(jwt));
    }

    @PostMapping("/{invitationId}/accept")
    public AccountResponse accept(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID invitationId) {
        return service.accept(SecurityConfig.userId(jwt), invitationId);
    }

    @PostMapping("/{invitationId}/decline")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void decline(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID invitationId) {
        service.decline(SecurityConfig.userId(jwt), invitationId);
    }
}
