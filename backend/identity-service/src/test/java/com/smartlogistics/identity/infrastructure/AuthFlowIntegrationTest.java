package com.smartlogistics.identity.infrastructure;

import com.smartlogistics.security.JwtValidation;
import com.smartlogistics.security.Permissions;
import com.smartlogistics.security.testing.TestKeys;
import com.smartlogistics.security.testing.TestTokens;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AuthFlowIntegrationTest extends AbstractIntegrationTest {

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void bootstrapAdminIsCreatedFromConfigurationWithAHashedPassword() {
        String hash = jdbc.sql("SELECT password_hash FROM users WHERE lower(email) = :e").param("e", ADMIN_EMAIL)
                .query(String.class).single();

        assertThat(hash).startsWith("{bcrypt}").doesNotContain(ADMIN_PASSWORD);
        assertThat(jdbc.sql("SELECT count(*) FROM user_roles ur JOIN users u ON u.id = ur.user_id "
                + "WHERE lower(u.email) = :e AND ur.role_name = 'ADMIN'").param("e", ADMIN_EMAIL)
                .query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM users WHERE lower(email) = :e").param("e", ADMIN_EMAIL)
                .query(Long.class).single()).as("bootstrap must be idempotent").isEqualTo(1);
    }

    @Test
    void loginReturnsAnAccessTokenThatPassesProductionValidationAndAnOpaqueRefreshToken() throws Exception {
        String body = login(ADMIN_EMAIL, ADMIN_PASSWORD);

        Jwt jwt = JwtValidation.decoder(TestKeys.PUBLIC, TestTokens.ISSUER, TestTokens.AUDIENCE)
                .decode(field(body, "$.accessToken"));
        assertThat(field(body, "$.tokenType")).isEqualTo("Bearer");
        assertThat(((Number) com.jayway.jsonpath.JsonPath.read(body, "$.expiresIn")).longValue()).isBetween(890L, 900L);
        assertThat(jwt.getClaimAsStringList("roles")).containsExactly("ADMIN");
        assertThat(jwt.getClaimAsStringList("permissions")).containsExactlyInAnyOrderElementsOf(Permissions.all());
        assertThat(jwt.getClaimAsString("email")).isEqualTo(ADMIN_EMAIL);

        String refresh = field(body, "$.refreshToken");
        assertThat(refresh).hasSize(43).matches("[A-Za-z0-9_-]+");
        // veritabaninda yalnizca ozeti bulunur
        assertThat(jdbc.sql("SELECT count(*) FROM refresh_tokens WHERE token_hash = :h").param("h", refresh)
                .query(Long.class).single()).isZero();
        assertThat(jdbc.sql("SELECT length(token_hash) FROM refresh_tokens ORDER BY issued_at DESC LIMIT 1")
                .query(Integer.class).single()).isEqualTo(64);
        assertThat(body).doesNotContain("password").doesNotContain("bcrypt");
    }

    @Test
    void loginIsCaseInsensitiveOnTheEmail() throws Exception {
        assertThat(loginStatus("ADMIN@TEST.LOCAL", ADMIN_PASSWORD)).isEqualTo(200);
    }

    @Test
    void everyKindOfLoginFailureLooksTheSameToTheClient() throws Exception {
        String inactive = uniqueEmail("inactive");
        String inactiveId = createUser(inactive, "[\"REPORT_VIEWER\"]");
        postJson("/api/v1/users/" + inactiveId + "/deactivate", "{}");
        String lockedEmail = uniqueEmail("locked");
        createUser(lockedEmail, "[\"REPORT_VIEWER\"]");
        for (int i = 0; i < 5; i++) {
            loginStatus(lockedEmail, "Wrong-Password-1" + i);
        }

        String wrongPassword = login(ADMIN_EMAIL, "Wrong-Password-123");
        String unknown = login("nobody-" + System.nanoTime() + "@example.com", STRONG);
        String inactiveBody = login(inactive, STRONG);
        String lockedBody = login(lockedEmail, STRONG); // dogru parola, ama kilitli

        assertThat(List.of(unknown, inactiveBody, lockedBody)).allSatisfy(b -> assertThat(b).isEqualTo(wrongPassword));
        assertThat(com.jayway.jsonpath.JsonPath.<Integer>read(wrongPassword, "$.status")).isEqualTo(401);
        assertThat(wrongPassword).contains("Invalid email or password");
        assertThat(loginStatus(inactive, STRONG)).isEqualTo(401);
    }

    @Test
    void accountIsLockedAfterFiveFailuresEvenForTheCorrectPasswordAndUnlocksAfterTheLockPeriod() throws Exception {
        String email = uniqueEmail("lock");
        createUser(email, "[\"REPORT_VIEWER\"]");

        for (int i = 0; i < 4; i++) {
            assertThat(loginStatus(email, "Wrong-Password-1" + i)).isEqualTo(401);
        }
        assertThat(loginStatus(email, STRONG)).as("4 failures: still allowed, resets the counter").isEqualTo(200);
        for (int i = 0; i < 5; i++) {
            assertThat(loginStatus(email, "Wrong-Password-1" + i)).isEqualTo(401);
        }

        assertThat(loginStatus(email, STRONG)).as("locked: even the right password is refused").isEqualTo(401);
        clock.advance(Duration.ofMinutes(14));
        assertThat(loginStatus(email, STRONG)).as("still inside the 15 minute lock").isEqualTo(401);
        clock.advance(Duration.ofMinutes(2));
        assertThat(loginStatus(email, STRONG)).as("lock expired").isEqualTo(200);
    }

    @Test
    void successfulLoginResetsTheFailureCounter() throws Exception {
        String email = uniqueEmail("reset");
        createUser(email, "[\"REPORT_VIEWER\"]");
        for (int i = 0; i < 3; i++) {
            loginStatus(email, "Wrong-Password-1" + i);
        }
        assertThat(loginStatus(email, STRONG)).isEqualTo(200);
        assertThat(jdbc.sql("SELECT failed_login_attempts FROM users WHERE email = :e").param("e", email)
                .query(Integer.class).single()).isZero();
        for (int i = 0; i < 4; i++) {
            loginStatus(email, "Wrong-Password-1" + i);
        }
        assertThat(loginStatus(email, STRONG)).as("only 4 consecutive failures since the reset").isEqualTo(200);
    }

    @Test
    void malformedLoginRequestsAreRejected() throws Exception {
        postJson("/api/v1/auth/login", "{}", null).andExpect(org.springframework.test.web.servlet.result
                .MockMvcResultMatchers.status().isBadRequest());
        postJson("/api/v1/auth/login", "{\"email\":\"\",\"password\":\"\"}", null).andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest());
    }
}
