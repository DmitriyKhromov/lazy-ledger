package com.lazyledger.accounts;

import com.lazyledger.common.ApiException;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class AccountAccess {

    private final AccountRepository accounts;
    private final AccountMemberRepository members;

    public AccountAccess(AccountRepository accounts, AccountMemberRepository members) {
        this.accounts = accounts;
        this.members = members;
    }

    public AccountEntity requireAccessible(UUID userId, UUID accountId) {
        return accounts.findAccessible(accountId, userId).orElseThrow(ApiException::notFound);
    }

    public AccountEntity requireShared(UUID userId, UUID accountId) {
        AccountEntity account = requireAccessible(userId, accountId);
        if (!account.isShared()) {
            throw ApiException.notFound();
        }
        return account;
    }

    /** Контур категорий/правил/бюджета/отчёта: без accountId личный, иначе общий счёт. */
    public Contour resolveContour(UUID userId, UUID accountId) {
        if (accountId == null) {
            return Contour.personal(userId);
        }
        requireShared(userId, accountId);
        return Contour.shared(accountId);
    }

    public List<UUID> accessibleIds(UUID userId) {
        return accounts.findAccessibleIds(userId);
    }

    public List<UUID> personalIds(UUID userId) {
        return accounts.findPersonalIds(userId);
    }

    public boolean isMember(UUID userId, UUID accountId) {
        return members.existsByAccountIdAndUserId(accountId, userId);
    }

    public AccountMemberEntity membership(UUID userId, UUID accountId) {
        return members.findByAccountIdAndUserId(accountId, userId).orElseThrow(ApiException::notFound);
    }
}
