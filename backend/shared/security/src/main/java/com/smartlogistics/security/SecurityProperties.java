package com.smartlogistics.security;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.core.io.Resource;

/** smartlogistics.security.* ayarlari. */
@ConfigurationProperties(prefix = "smartlogistics.security")
public record SecurityProperties(
        @DefaultValue Jwt jwt,
        /** Swagger/OpenAPI dokuman uclari kimliksiz acik mi (yalnizca yerel gelistirme icin onerilir). */
        @DefaultValue("false") boolean publicDocs,
        /** Uygulama baslarken @RequiresPermission'siz endpoint'i reddet. Kapatmak guvenli degildir. */
        @DefaultValue("true") boolean auditEndpoints,
        /**
         * Kimliksiz erisilebilen API yollari (yalnizca Identity'nin login/refresh/logout'u). Bu yollardaki endpoint'ler
         * yine de acikca {@code @PreAuthorize("permitAll()")} ile isaretlenmelidir (denetim bunu ister).
         */
        @DefaultValue java.util.List<String> publicPaths) {

    public record Jwt(
            /** Identity Service'in imza dogrulama (genel) anahtari, PEM (X.509 SubjectPublicKeyInfo). */
            Resource publicKeyLocation,
            @DefaultValue("smartlogistics-identity") String issuer,
            @DefaultValue("smartlogistics-api") String audience) {
    }
}
