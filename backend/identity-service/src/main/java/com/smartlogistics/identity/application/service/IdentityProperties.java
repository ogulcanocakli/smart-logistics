package com.smartlogistics.identity.application.service;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.core.io.Resource;

import java.time.Duration;

@ConfigurationProperties(prefix = "identity")
public record IdentityProperties(
        @DefaultValue Jwt jwt,
        @DefaultValue Lockout lockout,
        @DefaultValue Password password,
        @DefaultValue BootstrapAdmin bootstrapAdmin) {

    public record Jwt(Resource privateKeyLocation, @DefaultValue("15m") Duration accessTokenTtl,
                      @DefaultValue("7d") Duration refreshTokenTtl) {
    }

    /** Ardisik {@code maxFailedAttempts} basarisiz giristen sonra hesap {@code duration} boyunca kilitlenir. */
    public record Lockout(@DefaultValue("5") int maxFailedAttempts, @DefaultValue("15m") Duration duration) {
    }

    public record Password(@DefaultValue("12") int bcryptStrength) {
    }

    public record BootstrapAdmin(String email, String password) {
    }
}
