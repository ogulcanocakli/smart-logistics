package com.smartlogistics.security.testing;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import com.smartlogistics.security.Permissions;

import java.security.interfaces.RSAPrivateKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/** Testler icin imzali (veya bilerek bozuk) JWT'ler uretir. Uretilen token'lar gercek dogrulama kurallarindan gecer. */
public final class TestTokens {

    public static final String ISSUER = "smartlogistics-identity";
    public static final String AUDIENCE = "smartlogistics-api";

    private TestTokens() {
    }

    /** Tum izinlere sahip, magazaya bagli olmayan yonetici. */
    public static String admin() {
        return builder().permissions(Permissions.all()).roles(List.of("ADMIN")).email("admin@test.local").build();
    }

    public static String withPermissions(String... permissions) {
        return builder().permissions(List.of(permissions)).build();
    }

    /** Belirli bir magazaya bagli kullanici (satir bazli yetki). */
    public static String forStore(UUID storeId, String... permissions) {
        return builder().permissions(List.of(permissions)).roles(List.of("STORE_OPERATOR")).storeId(storeId).build();
    }

    public static String bearer(String token) {
        return "Bearer " + token;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {

        private String subject = UUID.randomUUID().toString();
        private String email = "user@test.local";
        private List<String> roles = List.of();
        private List<String> permissions = List.of();
        private UUID storeId;
        private String issuer = ISSUER;
        private String audience = AUDIENCE;
        private Instant issuedAt = Instant.now();
        private Duration lifetime = Duration.ofMinutes(15);
        private Instant notBefore;
        private RSAPrivateKey signingKey = TestKeys.PRIVATE;
        private final java.util.Map<String, Object> extraClaims = new java.util.LinkedHashMap<>();

        public Builder subject(String subject) { this.subject = subject; return this; }
        public Builder email(String email) { this.email = email; return this; }
        public Builder roles(List<String> roles) { this.roles = roles; return this; }
        public Builder permissions(List<String> permissions) { this.permissions = permissions; return this; }
        public Builder storeId(UUID storeId) { this.storeId = storeId; return this; }
        public Builder issuer(String issuer) { this.issuer = issuer; return this; }
        public Builder audience(String audience) { this.audience = audience; return this; }
        public Builder issuedAt(Instant issuedAt) { this.issuedAt = issuedAt; return this; }
        public Builder lifetime(Duration lifetime) { this.lifetime = lifetime; return this; }
        public Builder notBefore(Instant notBefore) { this.notBefore = notBefore; return this; }
        /** Ham (dogrulanmamis) ek talep: bozuk talep degerlerini denemek icin. */
        public Builder rawClaim(String name, Object value) { this.extraClaims.put(name, value); return this; }
        public Builder signedWith(RSAPrivateKey key) { this.signingKey = key; return this; }

        public Builder expired() {
            this.issuedAt = Instant.now().minus(Duration.ofHours(2));
            this.lifetime = Duration.ofMinutes(15);
            return this;
        }

        private JWTClaimsSet claims() {
            JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder().subject(subject).issuer(issuer)
                    .audience(audience).jwtID(UUID.randomUUID().toString()).issueTime(Date.from(issuedAt))
                    .expirationTime(Date.from(issuedAt.plus(lifetime))).claim("email", email).claim("roles", roles)
                    .claim("permissions", permissions);
            if (notBefore != null) {
                claims.notBeforeTime(Date.from(notBefore));
            }
            if (storeId != null) {
                claims.claim("storeId", storeId.toString());
            }
            extraClaims.forEach(claims::claim);
            return claims.build();
        }

        /** RS256 ile imzali token. */
        public String build() {
            try {
                SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims());
                jwt.sign(new RSASSASigner(signingKey));
                return jwt.serialize();
            } catch (JOSEException e) {
                throw new IllegalStateException(e);
            }
        }

        /** Imzasiz ("alg": "none") token: reddedilmelidir. */
        public String buildUnsigned() {
            return new PlainJWT(claims()).serialize();
        }

        /** HS256, genel anahtar baytlari gizli anahtar olarak kullanilarak imzalanmis token ("algorithm confusion"): reddedilmelidir. */
        public String buildHmacWithPublicKeyAsSecret() {
            try {
                byte[] secret = TestKeys.PUBLIC.getEncoded();
                SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims());
                jwt.sign(new MACSigner(secret));
                return jwt.serialize();
            } catch (JOSEException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
