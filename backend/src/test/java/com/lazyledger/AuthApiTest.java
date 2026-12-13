package com.lazyledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AuthApiTest extends IntegrationTestBase {

    private static String uniqueEmail() {
        return "auth-" + UUID.randomUUID() + "@x.ru";
    }

    @Test
    @DisplayName("AUTH-001: регистрация приводит email к нижнему регистру и не возвращает пароль")
    void registerNormalizesEmail() throws Exception {
        String email = uniqueEmail();
        String text = text(post(null, "/api/auth/register", body("email", " " + email.toUpperCase() + " ", "password", "password1"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email)));
        assertThat(text).doesNotContain("password").doesNotContain("hash");
    }

    @Test
    @DisplayName("AUTH-001: повторная регистрация email без учёта регистра даёт 409 EMAIL_ALREADY_EXISTS")
    void registerDuplicate() throws Exception {
        String email = uniqueEmail();
        post(null, "/api/auth/register", body("email", email, "password", "password1")).andExpect(status().isCreated());
        post(null, "/api/auth/register", body("email", email.toUpperCase(), "password", "password1"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_EXISTS"));
    }

    @Test
    @DisplayName("AUTH-001: короткий пароль, слишком длинный пароль и неверный email дают VALIDATION_ERROR")
    void registerValidation() throws Exception {
        post(null, "/api/auth/register", body("email", uniqueEmail(), "password", "1234567"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("password")));
        post(null, "/api/auth/register", body("email", uniqueEmail(), "password", "x".repeat(129)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        post(null, "/api/auth/register", body("email", "not-an-email", "password", "password1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("email")));
    }

    @Test
    @DisplayName("AUTH-001 / NFR-001: пароль хранится как Argon2id, хэши одинаковых паролей различаются")
    void passwordIsArgon2id() throws Exception {
        TestUser a = newUser();
        TestUser b = newUser();
        String hashA = jdbc.queryForObject("select password_hash from users where id = ?", String.class, a.id());
        String hashB = jdbc.queryForObject("select password_hash from users where id = ?", String.class, b.id());
        assertThat(hashA).startsWith("$argon2id$").doesNotContain("password1");
        assertThat(hashA).isNotEqualTo(hashB);
    }

    @Test
    @DisplayName("AUTH-002: вход с верным паролем выдаёт токен, который принимают защищённые эндпоинты")
    void loginSuccess() throws Exception {
        TestUser user = newUser();
        post(null, "/api/auth/login", body("email", user.email(), "password", "password1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(43200))
                .andExpect(jsonPath("$.accessToken", startsWith("ey")));
        get(user.token(), "/api/auth/me").andExpect(status().isOk());
    }

    @Test
    @DisplayName("AUTH-002: неверный пароль и несуществующий пользователь дают идентичный 401 INVALID_CREDENTIALS")
    void loginFailureIsUniform() throws Exception {
        TestUser user = newUser();
        String wrongPassword = text(post(null, "/api/auth/login", body("email", user.email(), "password", "wrong-password"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS")));
        String unknownUser = text(post(null, "/api/auth/login", body("email", uniqueEmail(), "password", "wrong-password"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS")));
        assertThat(unknownUser).isEqualTo(wrongPassword);
    }

    @Test
    @DisplayName("AUTH-002: пароль длиннее 128 символов при входе отклоняется как неверные учётные данные")
    void loginRejectsHugePassword() throws Exception {
        TestUser user = newUser();
        post(null, "/api/auth/login", body("email", user.email(), "password", "x".repeat(129)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }

    @Test
    @DisplayName("AUTH-004: /auth/me возвращает владельца токена")
    void me() throws Exception {
        TestUser user = newUser();
        get(user.token(), "/api/auth/me")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(user.id().toString()))
                .andExpect(jsonPath("$.email").value(user.email()));
    }
}
