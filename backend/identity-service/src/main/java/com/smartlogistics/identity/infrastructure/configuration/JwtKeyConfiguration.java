package com.smartlogistics.identity.infrastructure.configuration;

import com.smartlogistics.identity.application.service.IdentityProperties;
import com.smartlogistics.security.JwtValidation;
import com.smartlogistics.security.SecurityProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAPublicKeySpec;

/**
 * Imza (ozel) anahtari yalnizca bu serviste yuklenir (PEM PKCS#8, repoda DEGIL; scripts/generate-jwt-keys.sh).
 * Genel anahtar ozel anahtardan turetilir: Identity kendi yonetim uclarini da ayni kurallarla dogrular.
 */
@Configuration
public class JwtKeyConfiguration {

    @Bean
    RSAPrivateKey signingKey(IdentityProperties properties) throws IOException {
        if (properties.jwt().privateKeyLocation() == null || !properties.jwt().privateKeyLocation().exists()) {
            throw new IllegalStateException("identity.jwt.private-key-location does not point to a readable PEM file; "
                    + "generate keys with scripts/generate-jwt-keys.sh");
        }
        try (InputStream in = properties.jwt().privateKeyLocation().getInputStream()) {
            return RsaKeyConverters.pkcs8().convert(in);
        }
    }

    @Bean
    RSAPublicKey verificationKey(RSAPrivateKey privateKey) throws GeneralSecurityException {
        if (!(privateKey instanceof RSAPrivateCrtKey crt)) {
            throw new IllegalStateException("The signing key must be an RSA CRT private key");
        }
        BigInteger modulus = crt.getModulus();
        return (RSAPublicKey) KeyFactory.getInstance("RSA")
                .generatePublic(new RSAPublicKeySpec(modulus, crt.getPublicExponent()));
    }

    @Bean
    JwtDecoder jwtDecoder(RSAPublicKey verificationKey, SecurityProperties properties) {
        return JwtValidation.decoder(verificationKey, properties.jwt().issuer(), properties.jwt().audience());
    }
}
