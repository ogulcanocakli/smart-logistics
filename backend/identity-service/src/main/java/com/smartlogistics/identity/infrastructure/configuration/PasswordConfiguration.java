package com.smartlogistics.identity.infrastructure.configuration;

import com.smartlogistics.identity.application.service.IdentityProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Map;

/**
 * Parolalar BCrypt ile ozetlenir. DelegatingPasswordEncoder, hash'in basina "{bcrypt}" etiketi koyar: ileride daha guclu
 * bir algoritmaya (ornegin Argon2) gecildiginde eski hash'ler okunabilir kalir ve yeniden giriste yukseltilebilir.
 */
@Configuration
@EnableConfigurationProperties(IdentityProperties.class)
public class PasswordConfiguration {

    @Bean
    PasswordEncoder passwordEncoder(IdentityProperties properties) {
        return new DelegatingPasswordEncoder("bcrypt",
                Map.of("bcrypt", new BCryptPasswordEncoder(properties.password().bcryptStrength())));
    }
}
