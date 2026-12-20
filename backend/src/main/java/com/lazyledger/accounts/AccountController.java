package com.lazyledger.accounts;

import com.lazyledger.accounts.AccountService.AccountResponse;
import com.lazyledger.accounts.AccountService.CreateAccountRequest;
import com.lazyledger.accounts.AccountService.CreateInvitationRequest;
import com.lazyledger.accounts.AccountService.InvitationResponse;
import com.lazyledger.accounts.AccountService.NameRequest;
import com.lazyledger.accounts.ChangeLogService.ChangeLogPage;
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
@RequestMapping("/api/accounts")
public class AccountController {

    private final AccountService service;
    private final ChangeLogService changeLog;

    public AccountController(AccountService service, ChangeLogService changeLog) {
        this.service = service;
        this.changeLog = changeLog;
    }

    @GetMapping
    public List<AccountResponse> list(@AuthenticationPrincipal Jwt jwt) {
        return service.list(SecurityConfig.userId(jwt));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AccountResponse create(@AuthenticationPrincipal Jwt jwt, @RequestBody CreateAccountRequest request) {
        return service.create(SecurityConfig.userId(jwt), request);
    }

    @GetMapping("/{id}")
    public AccountResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return service.get(SecurityConfig.userId(jwt), id);
    }

    @PatchMapping("/{id}")
    public AccountResponse rename(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                  @RequestBody NameRequest request) {
        return service.rename(SecurityConfig.userId(jwt), id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        service.delete(SecurityConfig.userId(jwt), id);
    }

    @PostMapping("/{id}/invitations")
    @ResponseStatus(HttpStatus.CREATED)
    public InvitationResponse invite(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                     @RequestBody CreateInvitationRequest request) {
        return service.invite(SecurityConfig.userId(jwt), id, request);
    }

    @DeleteMapping("/{id}/invitations/{invitationId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancelInvitation(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                 @PathVariable UUID invitationId) {
        service.cancelInvitation(SecurityConfig.userId(jwt), id, invitationId);
    }

    @PostMapping("/{id}/leave")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leave(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        service.leave(SecurityConfig.userId(jwt), id);
    }

    @GetMapping("/{id}/changes")
    public ChangeLogPage changes(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                 @RequestParam(required = false) Integer page,
                                 @RequestParam(required = false) Integer size) {
        return changeLog.list(SecurityConfig.userId(jwt), id, page, size);
    }

    @PostMapping("/{id}/changes/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markRead(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        changeLog.markRead(SecurityConfig.userId(jwt), id);
    }
}
