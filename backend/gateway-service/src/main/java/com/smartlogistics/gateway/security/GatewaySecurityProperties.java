package com.smartlogistics.gateway.security;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.core.io.Resource;

/** smartlogistics.security.jwt.* — servislerle ayni ayar adlari (tek yapilandirma bicimi). */
@ConfigurationProperties(prefix = "smartlogistics.security.jwt")
public record GatewaySecurityProperties(
        /** Identity Service'in imza dogrulama (genel) anahtari, PEM (X.509 SubjectPublicKeyInfo). */
        Resource publicKeyLocation,
        @DefaultValue("smartlogistics-identity") String issuer,
        @DefaultValue("smartlogistics-api") String audience) {
}
