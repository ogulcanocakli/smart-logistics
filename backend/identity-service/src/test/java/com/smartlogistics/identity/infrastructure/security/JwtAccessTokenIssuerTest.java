package com.smartlogistics.identity.infrastructure.security;

import com.smartlogistics.identity.application.port.AccessTokenIssuer;
import com.smartlogistics.identity.application.service.IdentityProperties;
import com.smartlogistics.identity.domain.model.User;
import com.smartlogistics.security.JwtValidation;
import com.smartlogistics.security.SecurityProperties;
import com.smartlogistics.security.testing.TestKeys;
import com.smartlogistics.security.testing.TestTokens;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Uretilen token, tum servislerin kullandigi GERCEK dogrulama kurallarindan gecmeli. */
class JwtAccessTokenIssuerTest {

    private final SecurityProperties security = new SecurityProperties(
            new SecurityProperties.Jwt(null, TestTokens.ISSUER, TestTokens.AUDIENCE), false, true, java.util.List.of());
    private final IdentityProperties identity = new IdentityProperties(
            new IdentityProperties.Jwt(null, Duration.ofMinutes(15), Duration.ofDays(7)),
            new IdentityProperties.Lockout(5, Duration.ofMinutes(15)), new IdentityProperties.Password(4),
            new IdentityProperties.BootstrapAdmin(null, null));
    private final JwtAccessTokenIssuer issuer = new JwtAccessTokenIssuer(TestKeys.PRIVATE, TestKeys.PUBLIC, security,
            identity);

    private User user(UUID storeId, Set<String> roles) {
        Instant now = Instant.now();
        return new User(UUID.randomUUID(), "ali@example.com", "Ali", "{bcrypt}x", true, storeId, 0, null, null, roles,
                now, now, 0);
    }

    @Test
    void issuedTokenPassesTheProductionValidationAndCarriesTheExpectedClaims() {
        User user = user(null, Set.of("LOGISTICS_MANAGER"));
        Instant now = Instant.now();

        AccessTokenIssuer.IssuedToken token = issuer.issue(user, Set.of("order:read", "product:read"), now);
        Jwt jwt = JwtValidation.decoder(TestKeys.PUBLIC, TestTokens.ISSUER, TestTokens.AUDIENCE).decode(token.value());

        assertThat(jwt.getSubject()).isEqualTo(user.id().toString());
        assertThat(jwt.getClaimAsString("iss")).isEqualTo(TestTokens.ISSUER);
        assertThat(jwt.getAudience()).containsExactly(TestTokens.AUDIENCE);
        assertThat(jwt.getClaimAsString("email")).isEqualTo("ali@example.com");
        assertThat(jwt.getClaimAsStringList("roles")).containsExactly("LOGISTICS_MANAGER");
        assertThat(jwt.getClaimAsStringList("permissions")).containsExactly("order:read", "product:read");
        assertThat(jwt.getClaim("storeId") == null).isTrue();
        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(Duration.ofMinutes(15));
        assertThat(jwt.getId()).isNotBlank();
        assertThat(jwt.getHeaders()).containsEntry("alg", "RS256").containsKey("kid");
        assertThat(token.expiresAt()).isEqualTo(now.plus(Duration.ofMinutes(15)));
    }

    @Test
    void storeOperatorTokensCarryTheStoreScope() {
        UUID store = UUID.randomUUID();

        Jwt jwt = JwtValidation.decoder(TestKeys.PUBLIC, TestTokens.ISSUER, TestTokens.AUDIENCE)
                .decode(issuer.issue(user(store, Set.of("STORE_OPERATOR")), Set.of("order:read"), Instant.now()).value());

        assertThat(jwt.getClaimAsString("storeId")).isEqualTo(store.toString());
    }

    @Test
    void tokensDoNotContainSecrets() {
        User user = user(null, Set.of("ADMIN"));

        String token = issuer.issue(user, Set.of("user:manage"), Instant.now()).value();
        String payload = new String(java.util.Base64.getUrlDecoder().decode(token.split("\\.")[1]));

        assertThat(payload).doesNotContain("password").doesNotContain("bcrypt").doesNotContain("{bcrypt}x");
    }
}
