package com.smartlogistics.security;

import com.smartlogistics.security.testing.TestKeys;
import com.smartlogistics.security.testing.TestTokens;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

import java.security.KeyPair;
import java.security.interfaces.RSAPrivateKey;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Gercek dogrulama kurallari: gecerli token gecer; her bozuk/saldirgan token reddedilir. */
class JwtValidationTest {

    private final JwtDecoder decoder = JwtValidation.decoder(TestKeys.PUBLIC, TestTokens.ISSUER, TestTokens.AUDIENCE);

    private void assertRejected(String token) {
        assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void acceptsAValidToken() {
        Jwt jwt = decoder.decode(TestTokens.builder().permissions(List.of("order:read")).build());

        assertThat(jwt.getClaimAsString("iss")).isEqualTo(TestTokens.ISSUER);
        assertThat(jwt.getAudience()).contains(TestTokens.AUDIENCE);
        assertThat(jwt.getClaimAsStringList("permissions")).containsExactly("order:read");
    }

    @Test
    void rejectsExpiredTokens() {
        assertRejected(TestTokens.builder().expired().build());
    }

    @Test
    void toleratesOnlyAShortClockSkew() {
        // 10 sn once sona ermis: tolerans (30 sn) icinde
        assertThat(decoder.decode(TestTokens.builder().issuedAt(Instant.now().minus(Duration.ofMinutes(15))
                .minusSeconds(10)).lifetime(Duration.ofMinutes(15)).build())).isNotNull();
        // 2 dk once sona ermis: reddedilir
        assertRejected(TestTokens.builder().issuedAt(Instant.now().minus(Duration.ofMinutes(17)))
                .lifetime(Duration.ofMinutes(15)).build());
    }

    @Test
    void rejectsTokensThatAreNotValidYet() {
        assertRejected(TestTokens.builder().notBefore(Instant.now().plus(Duration.ofHours(1))).build());
    }

    @Test
    void rejectsWrongIssuerAndWrongOrMissingAudience() {
        assertRejected(TestTokens.builder().issuer("https://evil.example").build());
        assertRejected(TestTokens.builder().audience("some-other-api").build());
        assertRejected(TestTokens.builder().audience("").build());
    }

    @Test
    void rejectsTokensSignedWithAnotherKey() {
        KeyPair attacker = TestKeys.generate();

        assertRejected(TestTokens.builder().signedWith((RSAPrivateKey) attacker.getPrivate()).build());
    }

    @Test
    void rejectsUnsignedTokens() {
        assertRejected(TestTokens.builder().permissions(List.of("user:manage")).buildUnsigned());
    }

    @Test
    void rejectsTheHs256PublicKeyConfusionAttack() {
        assertRejected(TestTokens.builder().permissions(List.of("user:manage")).buildHmacWithPublicKeyAsSecret());
    }

    @Test
    void rejectsTamperedPayloads() {
        String token = TestTokens.builder().permissions(List.of("order:read")).build();
        String[] parts = token.split("\\.");
        String forged = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                "{\"sub\":\"x\",\"iss\":\"smartlogistics-identity\",\"aud\":\"smartlogistics-api\",\"exp\":9999999999,\"permissions\":[\"user:manage\"]}"
                        .getBytes());

        assertRejected(parts[0] + "." + forged + "." + parts[2]);
    }

    @Test
    void rejectsGarbage() {
        assertRejected("not-a-jwt");
        assertRejected("");
        assertRejected("a.b.c");
    }
}
