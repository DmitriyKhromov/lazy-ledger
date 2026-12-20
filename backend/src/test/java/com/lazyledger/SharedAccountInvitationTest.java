package com.lazyledger;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SharedAccountInvitationTest extends IntegrationTestBase {

    @Test
    @DisplayName("ACC-001: общий счёт создаётся с пустым контуром")
    void createShared() throws Exception {
        TestUser user = newUser();
        var created = post(user.token(), "/api/accounts", body("name", "Семья", "kind", "SHARED"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("SHARED"))
                .andExpect(jsonPath("$.partnerEmail").doesNotExist())
                .andExpect(jsonPath("$.unreadChangeCount").value(0));
        String id = read(created, "$.id");
        get(user.token(), "/api/categories?accountId=" + id)
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
        post(user.token(), "/api/accounts", body("name", "семья", "kind", "SHARED"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACCOUNT_NAME_TAKEN"));
        post(user.token(), "/api/accounts", body("name", "Другой", "kind", "JOINT"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    @DisplayName("ACC-002: общий счёт в списке после принятия; до принятия и чужой личный дают 404")
    void listAndVisibility() throws Exception {
        TestUser owner = newUser();
        TestUser partner = newUser();
        UUID personal = createAccount(owner, "Карта");
        UUID shared = createSharedAccount(owner, "Семья");
        String invitationId = read(post(owner.token(), "/api/accounts/" + shared + "/invitations",
                body("email", partner.email())), "$.id");
        get(partner.token(), "/api/accounts").andExpect(jsonPath("$[?(@.id=='" + shared + "')]", hasSize(0)));
        get(partner.token(), "/api/accounts/" + shared).andExpect(status().isNotFound());
        get(partner.token(), "/api/accounts/" + personal).andExpect(status().isNotFound());
        post(partner.token(), "/api/invitations/" + invitationId + "/accept", body()).andExpect(status().isOk());
        String listed = text(get(partner.token(), "/api/accounts").andExpect(status().isOk()));
        java.util.List<String> kinds = com.jayway.jsonpath.JsonPath.read(listed, "$[?(@.id=='" + shared + "')].kind");
        java.util.List<java.util.List<String>> owners = com.jayway.jsonpath.JsonPath.read(
                listed, "$[?(@.id=='" + shared + "')].ownerEmails");
        org.assertj.core.api.Assertions.assertThat(kinds).containsExactly("SHARED");
        org.assertj.core.api.Assertions.assertThat(owners.get(0)).hasSize(2);
    }

    @Test
    @DisplayName("ACC-005: приглашение зарегистрированного пользователя, до принятия счёт скрыт")
    void inviteHidesUntilAccept() throws Exception {
        TestUser owner = newUser();
        TestUser invitee = newUser();
        UUID account = createSharedAccount(owner, "Семья");
        post(owner.token(), "/api/accounts/" + account + "/invitations", body("email", invitee.email()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.inviteeEmail").value(invitee.email()));
        get(invitee.token(), "/api/invitations").andExpect(jsonPath("$", hasSize(1)));
        get(invitee.token(), "/api/accounts/" + account).andExpect(status().isNotFound());
        get(owner.token(), "/api/accounts/" + account)
                .andExpect(jsonPath("$.pendingInvitation.inviteeEmail").value(invitee.email()));
    }

    @Test
    @DisplayName("ACC-005: незарегистрированный email, свой email, личный счёт и повторное приглашение")
    void inviteConflicts() throws Exception {
        TestUser owner = newUser();
        TestUser invitee = newUser();
        UUID shared = createSharedAccount(owner, "Семья");
        UUID personal = createAccount(owner, "Карта");
        post(owner.token(), "/api/accounts/" + shared + "/invitations", body("email", "nobody@example.com"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVITEE_NOT_REGISTERED"));
        post(owner.token(), "/api/accounts/" + shared + "/invitations", body("email", owner.email()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CANNOT_INVITE_SELF"));
        post(owner.token(), "/api/accounts/" + personal + "/invitations", body("email", invitee.email()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACCOUNT_NOT_SHARED"));
        post(owner.token(), "/api/accounts/" + shared + "/invitations", body("email", invitee.email()))
                .andExpect(status().isCreated());
        post(owner.token(), "/api/accounts/" + shared + "/invitations", body("email", newUser().email()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVITATION_PENDING"));
        post(owner.token(), "/api/accounts/" + shared + "/invitations", body("email", "not-an-email"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        post(invitee.token(), "/api/accounts/" + shared + "/invitations", body("email", owner.email()))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("ACC-005: на счёте с двумя владельцами приглашение третьего даёт ACCOUNT_OWNERS_FULL")
    void ownersFull() throws Exception {
        TestUser owner = newUser();
        TestUser partner = newUser();
        TestUser third = newUser();
        UUID shared = createSharedAccount(owner, "Семья");
        inviteAndAccept(owner, partner, shared);
        post(owner.token(), "/api/accounts/" + shared + "/invitations", body("email", third.email()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACCOUNT_OWNERS_FULL"));
    }

    @Test
    @DisplayName("ACC-006: входящие приглашения, пустой список и скрытие после отмены или отклонения")
    void incomingInvitations() throws Exception {
        TestUser first = newUser();
        TestUser second = newUser();
        TestUser invitee = newUser();
        get(invitee.token(), "/api/invitations").andExpect(jsonPath("$", hasSize(0)));
        UUID a = createSharedAccount(first, "Семья");
        UUID b = createSharedAccount(second, "Дача");
        String firstInvite = read(post(first.token(), "/api/accounts/" + a + "/invitations",
                body("email", invitee.email())), "$.id");
        post(second.token(), "/api/accounts/" + b + "/invitations", body("email", invitee.email()))
                .andExpect(status().isCreated());
        get(invitee.token(), "/api/invitations")
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[*].accountName", org.hamcrest.Matchers.containsInAnyOrder("Семья", "Дача")));
        delete(first.token(), "/api/accounts/" + a + "/invitations/" + firstInvite).andExpect(status().isNoContent());
        get(invitee.token(), "/api/invitations").andExpect(jsonPath("$", hasSize(1)));
        String remaining = read(get(invitee.token(), "/api/invitations"), "$[0].id");
        post(invitee.token(), "/api/invitations/" + remaining + "/decline", body()).andExpect(status().isNoContent());
        get(invitee.token(), "/api/invitations").andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    @DisplayName("ACC-007: принятие делает вторым владельцем; занятое имя даёт 409")
    void acceptAndNameConflict() throws Exception {
        TestUser owner = newUser();
        TestUser invitee = newUser();
        UUID account = createSharedAccount(owner, "Семья");
        String invitationId = read(post(owner.token(), "/api/accounts/" + account + "/invitations",
                body("email", invitee.email())), "$.id");
        post(invitee.token(), "/api/invitations/" + invitationId + "/accept", body())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ownerEmails", hasSize(2)));
        get(invitee.token(), "/api/accounts/" + account).andExpect(status().isOk());

        TestUser other = newUser();
        createAccount(other, "Дом");
        UUID second = createSharedAccount(owner, "Дом");
        String secondInvite = read(post(owner.token(), "/api/accounts/" + second + "/invitations",
                body("email", other.email())), "$.id");
        post(other.token(), "/api/invitations/" + secondInvite + "/accept", body())
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACCOUNT_NAME_TAKEN"));
    }

    @Test
    @DisplayName("ACC-007: отклонение оставляет счёт недоступным, создатель может пригласить снова")
    void decline() throws Exception {
        TestUser owner = newUser();
        TestUser invitee = newUser();
        UUID account = createSharedAccount(owner, "Семья");
        String invitationId = read(post(owner.token(), "/api/accounts/" + account + "/invitations",
                body("email", invitee.email())), "$.id");
        post(invitee.token(), "/api/invitations/" + invitationId + "/decline", body())
                .andExpect(status().isNoContent());
        get(invitee.token(), "/api/accounts/" + account).andExpect(status().isNotFound());
        post(owner.token(), "/api/accounts/" + account + "/invitations", body("email", invitee.email()))
                .andExpect(status().isCreated());
        post(invitee.token(), "/api/invitations/" + invitationId + "/accept", body()).andExpect(status().isNotFound());
        post(newUser().token(), "/api/invitations/" + invitationId + "/decline", body())
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("ACC-008: отмена приглашения скрывает его у приглашённого")
    void cancel() throws Exception {
        TestUser owner = newUser();
        TestUser invitee = newUser();
        UUID account = createSharedAccount(owner, "Семья");
        String invitationId = read(post(owner.token(), "/api/accounts/" + account + "/invitations",
                body("email", invitee.email())), "$.id");
        delete(owner.token(), "/api/accounts/" + account + "/invitations/" + invitationId)
                .andExpect(status().isNoContent());
        get(invitee.token(), "/api/invitations").andExpect(jsonPath("$", hasSize(0)));
        get(invitee.token(), "/api/accounts/" + account).andExpect(status().isNotFound());
        delete(owner.token(), "/api/accounts/" + account + "/invitations/" + invitationId)
                .andExpect(status().isNotFound());
        delete(invitee.token(), "/api/accounts/" + account + "/invitations/" + invitationId)
                .andExpect(status().isNotFound());
        String again = read(post(owner.token(), "/api/accounts/" + account + "/invitations",
                body("email", invitee.email())), "$.id");
        post(invitee.token(), "/api/invitations/" + again + "/accept", body()).andExpect(status().isOk());
        delete(owner.token(), "/api/accounts/" + account + "/invitations/" + again).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("ACC-009: выход скрывает счёт у ушедшего, оставшийся может пригласить снова")
    void leave() throws Exception {
        TestUser owner = newUser();
        TestUser partner = newUser();
        UUID account = createSharedAccount(owner, "Семья");
        inviteAndAccept(owner, partner, account);
        importCsv(owner, account, HEADER + "2026-09-10;-10.00;Кофе\n").andExpect(status().isCreated());
        post(partner.token(), "/api/accounts/" + account + "/leave", body()).andExpect(status().isNoContent());
        get(partner.token(), "/api/accounts/" + account).andExpect(status().isNotFound());
        get(partner.token(), "/api/transactions?accountId=" + account).andExpect(jsonPath("$.totalElements").value(0));
        get(partner.token(), "/api/imports?accountId=" + account).andExpect(jsonPath("$", hasSize(0)));
        get(partner.token(), "/api/categories?accountId=" + account).andExpect(status().isNotFound());
        get(partner.token(), "/api/accounts/" + account + "/changes").andExpect(status().isNotFound());
        get(owner.token(), "/api/accounts/" + account)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.partnerEmail").value(org.hamcrest.Matchers.nullValue()));
        post(owner.token(), "/api/accounts/" + account + "/invitations", body("email", partner.email()))
                .andExpect(status().isCreated());
        String invitationId = read(get(partner.token(), "/api/invitations"), "$[0].id");
        post(partner.token(), "/api/invitations/" + invitationId + "/accept", body()).andExpect(status().isOk());
        get(partner.token(), "/api/accounts/" + account).andExpect(jsonPath("$.ownerEmails", hasSize(2)));
        post(newUser().token(), "/api/accounts/" + account + "/leave", body()).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("ACC-009: единственный владелец не может выйти, личный счёт тоже")
    void leaveRejected() throws Exception {
        TestUser owner = newUser();
        UUID shared = createSharedAccount(owner, "Семья");
        UUID personal = createAccount(owner, "Карта");
        post(owner.token(), "/api/accounts/" + shared + "/leave", body())
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACCOUNT_LAST_OWNER"));
        post(owner.token(), "/api/accounts/" + personal + "/leave", body())
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACCOUNT_NOT_SHARED"));
    }

    @Test
    @DisplayName("ACC-003: переименование общего счёта проверяет имена обоих владельцев")
    void renameChecksBothOwners() throws Exception {
        TestUser owner = newUser();
        TestUser partner = newUser();
        UUID shared = createSharedAccount(owner, "Семья");
        inviteAndAccept(owner, partner, shared);
        createAccount(partner, "Дом");
        patch(owner.token(), "/api/accounts/" + shared, body("name", "Дом"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACCOUNT_NAME_TAKEN"));
        patch(partner.token(), "/api/accounts/" + shared, body("name", "Общее"))
                .andExpect(status().isOk());
        get(owner.token(), "/api/accounts/" + shared).andExpect(jsonPath("$.name").value("Общее"));
    }

    @Test
    @DisplayName("ACC-004: второй владелец удаляет общий счёт вместе с операциями")
    void partnerDeletesShared() throws Exception {
        TestUser owner = newUser();
        TestUser partner = newUser();
        UUID account = createSharedAccount(owner, "Семья");
        inviteAndAccept(owner, partner, account);
        importCsv(owner, account, HEADER + "2026-09-10;-10.00;Кофе\n").andExpect(status().isCreated());
        post(partner.token(), "/api/categories",
                body("name", "Еда", "type", "EXPENSE", "accountId", account.toString()))
                .andExpect(status().isCreated());
        delete(partner.token(), "/api/accounts/" + account).andExpect(status().isNoContent());
        get(owner.token(), "/api/accounts/" + account).andExpect(status().isNotFound());
        get(owner.token(), "/api/transactions?accountId=" + account).andExpect(jsonPath("$.totalElements").value(0));
        get(owner.token(), "/api/categories?accountId=" + account).andExpect(status().isNotFound());
        get(owner.token(), "/api/accounts/" + account + "/changes").andExpect(status().isNotFound());
    }
}
