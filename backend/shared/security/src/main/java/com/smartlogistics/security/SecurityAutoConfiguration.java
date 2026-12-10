package com.smartlogistics.security;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Role;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.security.core.annotation.AnnotationTemplateExpressionDefaults;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.web.SecurityFilterChain;

import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.io.IOException;
import java.io.InputStream;
import java.security.interfaces.RSAPublicKey;

/**
 * Servlet servisleri icin JWT resource-server guvenligi: durumsuz oturum, her istek kimlik dogrulamali
 * (yalnizca saglik uclari ve istege bagli dokuman uclari aciktir), izinler {@link RequiresPermission} ile.
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass(HttpSecurity.class)
@EnableConfigurationProperties(SecurityProperties.class)
@EnableMethodSecurity
public class SecurityAutoConfiguration {

    /** {@link RequiresPermission}'daki {value} yer tutucusunun cozulmesi icin. */
    @Bean
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    static AnnotationTemplateExpressionDefaults templateExpressionDefaults() {
        return new AnnotationTemplateExpressionDefaults();
    }

    @Bean
    @ConditionalOnMissingBean(JwtDecoder.class)
    JwtDecoder jwtDecoder(SecurityProperties properties) throws IOException {
        if (properties.jwt().publicKeyLocation() == null) {
            throw new IllegalStateException("smartlogistics.security.jwt.public-key-location must be set "
                    + "(PEM public key of the Identity Service)");
        }
        RSAPublicKey key;
        try (InputStream in = properties.jwt().publicKeyLocation().getInputStream()) {
            key = RsaKeyConverters.x509().convert(in);
        }
        return JwtValidation.decoder(key, properties.jwt().issuer(), properties.jwt().audience());
    }

    @Bean
    @ConditionalOnMissingBean(SecurityFilterChain.class)
    SecurityFilterChain apiSecurityFilterChain(HttpSecurity http, SecurityProperties properties,
                                               org.springframework.core.env.Environment environment) throws Exception {
        // Ayri yonetim portu (management.server.port) verilmisse metrikler YALNIZCA o porttan, kimliksiz sunulur:
        // port yalnizca ic agda (Prometheus) erisilebilirdir, uygulama portundan metrik okunamaz (ADR-018).
        Integer managementPort = environment.getProperty("management.server.port", Integer.class);
        http.csrf(csrf -> csrf.disable()) // token tabanli, tarayici oturumu/cerezi yok
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers("/actuator/health/**", "/actuator/health", "/actuator/info").permitAll();
                    if (managementPort != null && managementPort > 0) {
                        auth.requestMatchers(request -> request.getLocalPort() == managementPort
                                && request.getRequestURI().startsWith("/actuator/")).permitAll();
                    }
                    if (!properties.publicPaths().isEmpty()) {
                        auth.requestMatchers(properties.publicPaths().toArray(String[]::new)).permitAll();
                    }
                    if (properties.publicDocs()) {
                        auth.requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll();
                    }
                    auth.anyRequest().authenticated();
                })
                .exceptionHandling(e -> e.authenticationEntryPoint(ProblemDetailSecurityHandlers.entryPoint())
                        .accessDeniedHandler(ProblemDetailSecurityHandlers.accessDeniedHandler()))
                .oauth2ResourceServer(o -> o
                        .authenticationEntryPoint(ProblemDetailSecurityHandlers.entryPoint())
                        .accessDeniedHandler(ProblemDetailSecurityHandlers.accessDeniedHandler())
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(new PermissionJwtConverter())));
        return http.build();
    }

    @Bean
    WebMvcConfigurer permissionCheckInterceptorConfigurer() {
        return new WebMvcConfigurer() {
            @Override
            public void addInterceptors(InterceptorRegistry registry) {
                registry.addInterceptor(new PermissionCheckInterceptor());
            }
        };
    }

    @Bean
    SecurityExceptionPassThroughAdvice securityExceptionPassThroughAdvice() {
        return new SecurityExceptionPassThroughAdvice();
    }

    @Bean
    @ConditionalOnProperty(prefix = "smartlogistics.security", name = "audit-endpoints", havingValue = "true",
            matchIfMissing = true)
    ControllerSecurityAudit controllerSecurityAudit() {
        return new ControllerSecurityAudit();
    }
}
