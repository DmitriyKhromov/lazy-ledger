package com.lazyledger.accounts;

import com.lazyledger.auth.UserEntity;
import com.lazyledger.auth.UserRepository;
import com.lazyledger.common.ApiException;
import com.lazyledger.common.Fields;
import com.lazyledger.transactions.AccountCount;
import com.lazyledger.transactions.TransactionRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class AccountService {

    public record PendingInvitation(UUID id, String inviteeEmail, Instant createdAt) {
    }

    public record AccountResponse(UUID id, String name, AccountKind kind, long transactionCount, List<String> ownerEmails,
                                  String partnerEmail, long unreadChangeCount, PendingInvitation pendingInvitation,
                                  Instant createdAt) {
    }

    public record CreateAccountRequest(String name, AccountKind kind) {
    }

    public record NameRequest(String name) {
    }

    public record CreateInvitationRequest(String email) {
    }

    public record InvitationResponse(UUID id, UUID accountId, String accountName, String inviterEmail, String inviteeEmail,
                                     Instant createdAt) {
    }

    private final AccountRepository accounts;
    private final AccountMemberRepository members;
    private final AccountInvitationRepository invitations;
    private final AccountAccess access;
    private final ChangeLogService changeLog;
    private final TransactionRepository transactions;
    private final UserRepository users;

    public AccountService(AccountRepository accounts, AccountMemberRepository members,
                          AccountInvitationRepository invitations, AccountAccess access, ChangeLogService changeLog,
                          TransactionRepository transactions, UserRepository users) {
        this.accounts = accounts;
        this.members = members;
        this.invitations = invitations;
        this.access = access;
        this.changeLog = changeLog;
        this.transactions = transactions;
        this.users = users;
    }

    /** ACC-002. */
    @Transactional(readOnly = true)
    public List<AccountResponse> list(UUID userId) {
        Map<UUID, Long> counts = transactions.countByAccount(userId).stream()
                .collect(Collectors.toMap(AccountCount::accountId, AccountCount::count, Long::sum, HashMap::new));
        return accounts.findAccessible(userId).stream()
                .sorted(Comparator.comparing(AccountEntity::getName, String.CASE_INSENSITIVE_ORDER))
                .map(a -> toResponse(userId, a, counts.getOrDefault(a.getId(), 0L)))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<UUID> listIds(UUID userId) {
        return access.accessibleIds(userId);
    }

    @Transactional(readOnly = true)
    public AccountResponse get(UUID userId, UUID id) {
        AccountEntity account = find(userId, id);
        return toResponse(userId, account, transactions.countByAccountId(id));
    }

    /** ACC-001. */
    public AccountResponse create(UUID userId, CreateAccountRequest request) {
        String name = validName(request == null ? null : request.name());
        AccountKind kind = request == null || request.kind() == null ? AccountKind.PERSONAL : request.kind();
        if (accounts.existsVisibleName(userId, name)) {
            throw nameTaken();
        }
        AccountEntity saved = accounts.saveAndFlush(new AccountEntity(name, kind));
        members.saveAndFlush(new AccountMemberEntity(saved.getId(), userId));
        return toResponse(userId, saved, 0);
    }

    /** ACC-003. */
    public AccountResponse rename(UUID userId, UUID id, NameRequest request) {
        AccountEntity account = find(userId, id);
        String name = validName(request == null ? null : request.name());
        for (AccountMemberEntity member : members.findByAccountId(id)) {
            if (accounts.existsVisibleNameExcluding(member.getUserId(), name, id)) {
                throw nameTaken();
            }
        }
        account.setName(name);
        accounts.saveAndFlush(account);
        changeLog.record(account, userId, "ACCOUNT_RENAMED", "Счёт переименован в «" + name + "»", null, null);
        return toResponse(userId, account, transactions.countByAccountId(id));
    }

    /** ACC-004. */
    public void delete(UUID userId, UUID id) {
        find(userId, id);
        accounts.deleteByAccountId(id);
    }

    /** ACC-005. */
    public InvitationResponse invite(UUID userId, UUID accountId, CreateInvitationRequest request) {
        AccountEntity account = find(userId, accountId);
        if (!account.isShared()) {
            throw ApiException.conflict("ACCOUNT_NOT_SHARED", "Приглашать можно только на общий счёт");
        }
        Fields f = new Fields();
        String email = f.email("email", request == null ? null : request.email());
        f.check();
        UserEntity actor = users.findById(userId).orElseThrow(ApiException::notFound);
        if (email.equals(actor.getEmail())) {
            throw ApiException.conflict("CANNOT_INVITE_SELF", "Нельзя пригласить себя");
        }
        UserEntity invitee = users.findByEmail(email)
                .orElseThrow(() -> ApiException.conflict("INVITEE_NOT_REGISTERED",
                        "Пользователь с таким email не зарегистрирован"));
        if (members.countByAccountId(accountId) >= 2) {
            throw ApiException.conflict("ACCOUNT_OWNERS_FULL", "На счёте уже два владельца");
        }
        if (invitations.findByAccountIdAndStatus(accountId, InvitationStatus.PENDING).isPresent()) {
            throw ApiException.conflict("INVITATION_PENDING", "На счёте уже есть активное приглашение");
        }
        AccountInvitationEntity saved = invitations.saveAndFlush(
                new AccountInvitationEntity(accountId, userId, invitee.getId()));
        changeLog.record(account, userId, "INVITATION_CREATED", "Приглашён " + invitee.getEmail(), null, null);
        return toInvitation(saved, account.getName());
    }

    /** ACC-006. */
    @Transactional(readOnly = true)
    public List<InvitationResponse> incoming(UUID userId) {
        List<AccountInvitationEntity> found = invitations.findByInviteeUserIdAndStatusOrderByCreatedAtDesc(
                userId, InvitationStatus.PENDING);
        List<InvitationResponse> result = new ArrayList<>();
        for (AccountInvitationEntity invitation : found) {
            String accountName = accounts.findById(invitation.getAccountId()).map(AccountEntity::getName).orElse("");
            result.add(toInvitation(invitation, accountName));
        }
        return result;
    }

    /** ACC-007. */
    public AccountResponse accept(UUID userId, UUID invitationId) {
        AccountInvitationEntity invitation = invitations
                .findByIdAndInviteeUserIdAndStatus(invitationId, userId, InvitationStatus.PENDING)
                .orElseThrow(ApiException::notFound);
        AccountEntity account = accounts.findById(invitation.getAccountId()).orElseThrow(ApiException::notFound);
        if (accounts.existsVisibleName(userId, account.getName())) {
            throw nameTaken();
        }
        if (members.countByAccountId(account.getId()) >= 2) {
            throw ApiException.conflict("ACCOUNT_OWNERS_FULL", "На счёте уже два владельца");
        }
        invitation.setStatus(InvitationStatus.ACCEPTED);
        invitations.saveAndFlush(invitation);
        members.saveAndFlush(new AccountMemberEntity(account.getId(), userId));
        UserEntity invitee = users.findById(userId).orElseThrow(ApiException::notFound);
        changeLog.record(account, userId, "OWNER_JOINED", invitee.getEmail() + " стал владельцем", null, null);
        return toResponse(userId, account, transactions.countByAccountId(account.getId()));
    }

    /** ACC-007. */
    public void decline(UUID userId, UUID invitationId) {
        AccountInvitationEntity invitation = invitations
                .findByIdAndInviteeUserIdAndStatus(invitationId, userId, InvitationStatus.PENDING)
                .orElseThrow(ApiException::notFound);
        invitation.setStatus(InvitationStatus.DECLINED);
        invitations.saveAndFlush(invitation);
        AccountEntity account = accounts.findById(invitation.getAccountId()).orElseThrow(ApiException::notFound);
        UserEntity invitee = users.findById(userId).orElseThrow(ApiException::notFound);
        changeLog.record(account, userId, "INVITATION_DECLINED", invitee.getEmail() + " отклонил приглашение", null, null);
    }

    /** ACC-008. */
    public void cancelInvitation(UUID userId, UUID accountId, UUID invitationId) {
        AccountEntity account = find(userId, accountId);
        AccountInvitationEntity invitation = invitations
                .findByIdAndAccountIdAndStatus(invitationId, accountId, InvitationStatus.PENDING)
                .orElseThrow(ApiException::notFound);
        invitation.setStatus(InvitationStatus.CANCELLED);
        invitations.saveAndFlush(invitation);
        UserEntity invitee = users.findById(invitation.getInviteeUserId()).orElseThrow(ApiException::notFound);
        changeLog.record(account, userId, "INVITATION_CANCELLED", "Приглашение для " + invitee.getEmail() + " отменено",
                null, null);
    }

    /** ACC-009. */
    public void leave(UUID userId, UUID accountId) {
        AccountEntity account = find(userId, accountId);
        if (!account.isShared()) {
            throw ApiException.conflict("ACCOUNT_NOT_SHARED", "Выйти можно только из общего счёта");
        }
        if (members.countByAccountId(accountId) < 2) {
            throw ApiException.conflict("ACCOUNT_LAST_OWNER", "Единственный владелец удаляет счёт, а не выходит из него");
        }
        UserEntity actor = users.findById(userId).orElseThrow(ApiException::notFound);
        members.deleteMember(accountId, userId);
        changeLog.record(account, userId, "OWNER_LEFT", actor.getEmail() + " вышел из счёта", null, null);
    }

    /** Доступный счёт или 404; используется и другими модулями. */
    @Transactional(readOnly = true)
    public AccountEntity find(UUID userId, UUID id) {
        return access.requireAccessible(userId, id);
    }

    /** Счёт с блокировкой строки до конца транзакции (импорт, IMP-007) или 404. */
    public AccountEntity findForUpdate(UUID userId, UUID id) {
        access.requireAccessible(userId, id);
        return accounts.findForUpdate(id).orElseThrow(ApiException::notFound);
    }

    private AccountResponse toResponse(UUID userId, AccountEntity account, long count) {
        List<AccountMemberEntity> owners = members.findByAccountId(account.getId());
        List<String> ownerEmails = owners.stream()
                .map(m -> users.findById(m.getUserId()).map(UserEntity::getEmail).orElse(""))
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .toList();
        String partnerEmail = ownerEmails.stream()
                .filter(email -> users.findById(userId).map(u -> !u.getEmail().equals(email)).orElse(true))
                .findFirst()
                .orElse(null);
        if (!account.isShared()) {
            partnerEmail = null;
        }
        PendingInvitation pending = null;
        if (account.isShared()) {
            pending = invitations.findByAccountIdAndStatus(account.getId(), InvitationStatus.PENDING)
                    .map(inv -> new PendingInvitation(inv.getId(),
                            users.findById(inv.getInviteeUserId()).map(UserEntity::getEmail).orElse(""),
                            inv.getCreatedAt()))
                    .orElse(null);
        }
        return new AccountResponse(account.getId(), account.getName(), account.getKind(), count, ownerEmails,
                partnerEmail, changeLog.unreadCount(userId, account), pending, account.getCreatedAt());
    }

    private InvitationResponse toInvitation(AccountInvitationEntity invitation, String accountName) {
        return new InvitationResponse(invitation.getId(), invitation.getAccountId(), accountName,
                users.findById(invitation.getInviterUserId()).map(UserEntity::getEmail).orElse(""),
                users.findById(invitation.getInviteeUserId()).map(UserEntity::getEmail).orElse(""),
                invitation.getCreatedAt());
    }

    private static String validName(String raw) {
        Fields f = new Fields();
        String name = f.text("name", raw, 100);
        f.check();
        return name;
    }

    private static ApiException nameTaken() {
        return ApiException.conflict("ACCOUNT_NAME_TAKEN", "Счёт с таким названием уже существует");
    }
}
