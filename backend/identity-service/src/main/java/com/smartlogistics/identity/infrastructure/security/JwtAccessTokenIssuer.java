package com.smartlogistics.identity.infrastructure.security;

import com.smartlogistics.identity.application.port.AccessTokenIssuer;
import com.smartlogistics.identity.application.service.IdentityProperties;
import com.smartlogistics.identity.domain.model.User;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.SecurityContext;
import com.smartlogistics.security.SecurityProperties;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Access token'i RS256 ile imzalar. Claim'ler: iss, aud, sub (kullanici id), email, roles, permissions ve (STORE_OPERATOR icin)
 * storeId. Izinler token'dadir (her istekte Identity'ye gidilmez); iptal/rol degisikligi en gec token omru (15 dk)
 * sonunda, yenilemede etkili olur (ADR-010).
 */
@Component
class JwtAccessTokenIssuer implements AccessTokenIssuer {

    private final NimbusJwtEncoder encoder;
    private final String keyId;
    private final String issuer;
    private final String audience;
    private final IdentityProperties properties;

    JwtAccessTokenIssuer(RSAPrivateKey privateKey, RSAPublicKey publicKey, SecurityProperties security,
                         IdentityProperties properties) {
        this.keyId = thumbprint(publicKey);
        RSAKey jwk = new RSAKey.Builder(publicKey).privateKey(privateKey).keyID(keyId).build();
        this.encoder = new NimbusJwtEncoder(new ImmutableJWKSet<SecurityContext>(new JWKSet(jwk)));
        this.issuer = security.jwt().issuer();
        this.audience = security.jwt().audience();
        this.properties = properties;
    }

    @Override
    public IssuedToken issue(User user, Set<String> permissions, Instant now) {
        Instant expiresAt = now.plus(properties.jwt().accessTokenTtl());
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder().issuer(issuer).audience(List.of(audience))
                .subject(user.id().toString()).issuedAt(now).expiresAt(expiresAt).id(UUID.randomUUID().toString())
                .claim("email", user.email()).claim("roles", List.copyOf(new TreeSet<>(user.roles())))
                .claim("permissions", List.copyOf(new TreeSet<>(permissions)));
        if (user.storeId() != null) {
            claims.claim("storeId", user.storeId().toString());
        }
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).keyId(keyId).build();
        String token = encoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
        return new IssuedToken(token, expiresAt);
    }

    private static String thumbprint(RSAPublicKey key) {
        try {
            return new RSAKey.Builder(key).build().computeThumbprint().toString();
        } catch (com.nimbusds.jose.JOSEException e) {
            throw new IllegalStateException(e);
        }
    }
}
