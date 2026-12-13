package com.lazyledger;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;

class SecurityTest extends IntegrationTestBase {

    @Autowired
    JwtEncoder encoder;

    @Test
    @DisplayName("AUTH-003 / NFR-002: запрос без токена даёт 401 UNAUTHORIZED в формате problem+json")
    void noToken() throws Exception {
        get(null, "/api/accounts")
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        get(null, "/api/categories").andExpect(status().isUnauthorized());
        get(null, "/api/rules").andExpect(status().isUnauthorized());
        get(null, "/api/auth/me").andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("AUTH-003: мусорный токен даёт 401 UNAUTHORIZED")
    void garbageToken() throws Exception {
        get("not-a-jwt", "/api/accounts")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    @DisplayName("AUTH-003: просроченный токен даёт 401 UNAUTHORIZED")
    void expiredToken() throws Exception {
        Instant past = Instant.now().minusSeconds(3600);
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(UUID.randomUUID().toString()).issuedAt(past.minusSeconds(60)).expiresAt(past).build();
        String token = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
        get(token, "/api/accounts")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    @DisplayName("AUTH-003: токен с подделанной подписью даёт 401 UNAUTHORIZED")
    void tamperedToken() throws Exception {
        TestUser user = newUser();
        String token = user.token();
        char last = token.charAt(token.length() - 1);
        String tampered = token.substring(0, token.length() - 1) + (last == 'A' ? 'B' : 'A');
        get(tampered, "/api/accounts")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    @DisplayName("AUTH-003: health доступен без токена")
    void healthIsPublic() throws Exception {
        get(null, "/api/actuator/health").andExpect(status().isOk());
    }
}
