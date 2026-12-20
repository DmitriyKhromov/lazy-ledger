package com.lazyledger.accounts;

import com.lazyledger.auth.UserRepository;
import com.lazyledger.common.ApiException;
import com.lazyledger.common.Fields;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class ChangeLogService {

    public static final int DEFAULT_PAGE_SIZE = 50;
    public static final int MAX_PAGE_SIZE = 200;

    public record ChangeLogEntry(UUID id, UUID accountId, String actorEmail, Instant createdAt, String action,
                                 String summary, UUID importId, Integer affectedCount) {
    }

    public record ChangeLogPage(List<ChangeLogEntry> content, int page, int size, long totalElements, int totalPages,
                                long unreadChangeCount) {
    }

    private final AccountAccess access;
    private final AccountChangeRepository changes;
    private final AccountChangeReadRepository reads;
    private final UserRepository users;

    public ChangeLogService(AccountAccess access, AccountChangeRepository changes, AccountChangeReadRepository reads,
                            UserRepository users) {
        this.access = access;
        this.changes = changes;
        this.reads = reads;
        this.users = users;
    }

    public void record(AccountEntity account, UUID actorId, String action, String summary, UUID importId,
                       Integer affectedCount) {
        if (!account.isShared()) {
            return;
        }
        changes.saveAndFlush(new AccountChangeEntity(account.getId(), actorId, action, summary, importId, affectedCount));
    }

    @Transactional(readOnly = true)
    public long unreadCount(UUID userId, AccountEntity account) {
        if (!account.isShared()) {
            return 0;
        }
        AccountMemberEntity member = access.membership(userId, account.getId());
        Instant after = reads.findByAccountIdAndUserId(account.getId(), userId)
                .map(AccountChangeReadEntity::getLastReadAt)
                .orElse(Instant.EPOCH);
        return changes.countUnread(account.getId(), userId, member.getJoinedAt(), after);
    }

    @Transactional(readOnly = true)
    public ChangeLogPage list(UUID userId, UUID accountId, Integer page, Integer size) {
        AccountEntity account = access.requireShared(userId, accountId);
        Fields f = new Fields();
        int pageNumber = page == null ? 0 : page;
        int pageSize = size == null ? DEFAULT_PAGE_SIZE : size;
        if (pageNumber < 0) {
            f.add("page", "Номер страницы не может быть отрицательным");
        }
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            f.add("size", "Размер страницы от 1 до " + MAX_PAGE_SIZE);
        }
        f.check();
        AccountMemberEntity member = access.membership(userId, accountId);
        Page<AccountChangeEntity> result = changes.findVisible(accountId, member.getJoinedAt(),
                PageRequest.of(pageNumber, pageSize));
        Map<UUID, String> emails = new HashMap<>();
        List<ChangeLogEntry> content = result.getContent().stream()
                .map(c -> new ChangeLogEntry(c.getId(), c.getAccountId(), email(emails, c.getActorUserId()),
                        c.getCreatedAt(), c.getAction(), c.getSummary(), c.getImportId(), c.getAffectedCount()))
                .toList();
        return new ChangeLogPage(content, result.getNumber(), result.getSize(), result.getTotalElements(),
                result.getTotalPages(), unreadCount(userId, account));
    }

    public void markRead(UUID userId, UUID accountId) {
        access.requireShared(userId, accountId);
        Instant now = Instant.now();
        AccountChangeReadEntity existing = reads.findByAccountIdAndUserId(accountId, userId).orElse(null);
        if (existing == null) {
            reads.saveAndFlush(new AccountChangeReadEntity(accountId, userId, now));
        } else {
            existing.setLastReadAt(now);
            reads.saveAndFlush(existing);
        }
    }

    private String email(Map<UUID, String> cache, UUID userId) {
        if (userId == null) {
            return "";
        }
        return cache.computeIfAbsent(userId, id -> users.findById(id).map(u -> u.getEmail()).orElse(""));
    }
}
