package com.smartlogistics.gateway.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.security.core.userdetails.ReactiveUserDetailsService;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.util.List;

import org.springframework.security.converter.RsaKeyConverters;

/**
 * Gateway guvenligi: kenarda KIMLIK DOGRULAMA (gecerli, imzali, suresi dolmamis JWT) uygulanir; kaba yetkilendirme
 * degil. Ayrintili izin ve magaza kapsami kontrolleri her servistedir (derinlemesine savunma): gateway atlansa bile
 * (ag icinden dogrudan erisim) servisler ayni token'i yeniden dogrular.
 *
 * <p>Kimliksiz yalnizca: login/refresh/logout (POST), saglik/info uclari ve CORS preflight (OPTIONS). Diger tum
 * actuator uclari (gateway rotalari, metrikler) disariya kapalidir.
 */
@Configuration
@EnableWebFluxSecurity
@EnableConfigurationProperties(GatewaySecurityProperties.class)
public class GatewaySecurityConfiguration {

    private static final Logger log = LoggerFactory.getLogger(GatewaySecurityConfiguration.class);
    private static final Duration CLOCK_SKEW = Duration.ofSeconds(30);

    static final String[] PUBLIC_AUTH_PATHS = {"/api/v1/auth/login", "/api/v1/auth/refresh", "/api/v1/auth/logout"};

    @Bean
    ReactiveJwtDecoder reactiveJwtDecoder(GatewaySecurityProperties properties) throws IOException {
        if (properties.publicKeyLocation() == null) {
            throw new IllegalStateException("smartlogistics.security.jwt.public-key-location must be set "
                    + "(PEM public key of the Identity Service)");
        }
        RSAPublicKey key;
        try (InputStream in = properties.publicKeyLocation().getInputStream()) {
            key = RsaKeyConverters.x509().convert(in);
        }
        // Yalnizca RS256: "none" ve HS256/genel-anahtar karisikligi saldirilari reddedilir.
        NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder.withPublicKey(key)
                .signatureAlgorithm(SignatureAlgorithm.RS256).build();
        decoder.setJwtValidator(validator(properties.issuer(), properties.audience()));
        return decoder;
    }

    static OAuth2TokenValidator<Jwt> validator(String issuer, String audience) {
        OAuth2TokenValidator<Jwt> issuerValidator = new JwtClaimValidator<>(JwtClaimNames.ISS, issuer::equals);
        OAuth2TokenValidator<Jwt> audienceValidator = token -> {
            List<String> aud = token.getAudience();
            return aud != null && aud.contains(audience) ? OAuth2TokenValidatorResult.success()
                    : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Invalid audience", null));
        };
        return new DelegatingOAuth2TokenValidator<>(new JwtTimestampValidator(CLOCK_SKEW), issuerValidator,
                audienceValidator);
    }

    @Bean
    SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http, ReactiveJwtDecoder decoder,
                                                  org.springframework.core.env.Environment environment) {
        // Ayri yonetim portu verilmisse metrikler yalnizca o porttan (ic ag, Prometheus) kimliksiz sunulur; dis kapi
        // (8080) uzerinden /actuator/** hep reddedilir (ADR-018).
        Integer managementPort = environment.getProperty("management.server.port", Integer.class);
        org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher managementRequest = exchange -> {
            var local = exchange.getRequest().getLocalAddress();
            boolean match = managementPort != null && managementPort > 0 && local != null
                    && local.getPort() == managementPort && exchange.getRequest().getPath().value().startsWith("/actuator/");
            return match ? org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher.MatchResult.match()
                    : org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher.MatchResult.notMatch();
        };
        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable) // token tabanli; tarayici oturumu/cerezi yok
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)
                .requestCache(c -> c.disable())
                .authorizeExchange(auth -> auth
                        .pathMatchers(HttpMethod.OPTIONS, "/**").permitAll() // CORS preflight kimlik tasimaz
                        .pathMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**", "/actuator/info")
                        .permitAll()
                        .matchers(managementRequest).permitAll()
                        .pathMatchers("/actuator/**").denyAll()
                        .pathMatchers(HttpMethod.POST, PUBLIC_AUTH_PATHS).permitAll()
                        .anyExchange().authenticated())
                .exceptionHandling(e -> e.authenticationEntryPoint(entryPoint()).accessDeniedHandler(accessDenied()))
                .oauth2ResourceServer(o -> o.authenticationEntryPoint(entryPoint())
                        .accessDeniedHandler(accessDenied()).jwt(j -> j.jwtDecoder(decoder)))
                .build();
    }

    /** Istemciye token/ayrinti sizdirmayan, sabit 401 govdesi (RFC 9457). */
    static ServerAuthenticationEntryPoint entryPoint() {
        return (ServerWebExchange exchange, AuthenticationException ex) -> {
            log.debug("Unauthorized {} {}: {}", exchange.getRequest().getMethod(), exchange.getRequest().getPath(),
                    ex.getClass().getSimpleName());
            exchange.getResponse().getHeaders().set("WWW-Authenticate", "Bearer");
            return write(exchange.getResponse(), HttpStatus.UNAUTHORIZED, "Unauthorized",
                    "Authentication is required or the token is invalid.");
        };
    }

    static ServerAccessDeniedHandler accessDenied() {
        return (exchange, ex) -> write(exchange.getResponse(), HttpStatus.FORBIDDEN, "Forbidden",
                "You do not have permission to perform this action.");
    }

    private static Mono<Void> write(ServerHttpResponse response, HttpStatus status, String title, String detail) {
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        String body = "{\"type\":\"about:blank\",\"title\":\"" + title + "\",\"status\":" + status.value()
                + ",\"detail\":\"" + detail + "\"}";
        DataBuffer buffer = response.bufferFactory().wrap(body.getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }
}
