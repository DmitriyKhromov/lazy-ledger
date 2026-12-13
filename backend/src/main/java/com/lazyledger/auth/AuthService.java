package com.lazyledger.auth;

import com.lazyledger.auth.AuthDtos.LoginRequest;
import com.lazyledger.auth.AuthDtos.RegisterRequest;
import com.lazyledger.auth.AuthDtos.TokenResponse;
import com.lazyledger.auth.AuthDtos.UserResponse;
import com.lazyledger.common.ApiException;
import com.lazyledger.common.Fields;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

    static final int PASSWORD_MIN = 8;
    static final int PASSWORD_MAX = 128;

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    /** Фиктивный хэш: выравнивает время ответа, когда пользователя не существует (AUTH-002). */
    private final String dummyHash;

    public AuthService(UserRepository users, PasswordEncoder encoder, JwtService jwt) {
        this.users = users;
        this.encoder = encoder;
        this.jwt = jwt;
        this.dummyHash = encoder.encode("dummy-password-for-timing");
    }

    /** AUTH-001. */
    public UserResponse register(RegisterRequest request) {
        Fields f = new Fields();
        String email = f.email("email", request.email());
        f.length("password", request.password(), PASSWORD_MIN, PASSWORD_MAX);
        f.check();

        if (users.existsByEmail(email)) {
            throw emailTaken();
        }
        try {
            UserEntity saved = users.saveAndFlush(new UserEntity(email, encoder.encode(request.password())));
            return new UserResponse(saved.getId(), saved.getEmail());
        } catch (DataIntegrityViolationException e) {
            throw emailTaken();
        }
    }

    /** AUTH-002. Одинаковый ответ для неверного пароля и несуществующего пользователя. */
    public TokenResponse login(LoginRequest request) {
        if (request.email() == null || request.password() == null || request.password().length() > PASSWORD_MAX) {
            throw invalidCredentials();
        }
        UserEntity user = users.findByEmail(request.email().trim().toLowerCase()).orElse(null);
        boolean matches = encoder.matches(request.password(), user != null ? user.getPasswordHash() : dummyHash);
        if (user == null || !matches) {
            throw invalidCredentials();
        }
        return jwt.issue(user.getId());
    }

    /** AUTH-004. */
    public UserResponse me(UUID userId) {
        UserEntity user = users.findById(userId).orElseThrow(() ->
                ApiException.unauthorized("UNAUTHORIZED", "Требуется аутентификация"));
        return new UserResponse(user.getId(), user.getEmail());
    }

    private static ApiException emailTaken() {
        return ApiException.conflict("EMAIL_ALREADY_EXISTS", "Пользователь с таким email уже существует");
    }

    private static ApiException invalidCredentials() {
        return ApiException.unauthorized("INVALID_CREDENTIALS", "Неверный email или пароль");
    }
}
