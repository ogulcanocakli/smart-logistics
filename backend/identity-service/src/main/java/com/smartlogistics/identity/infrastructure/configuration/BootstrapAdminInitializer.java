package com.smartlogistics.identity.infrastructure.configuration;

import com.smartlogistics.identity.application.service.IdentityProperties;
import com.smartlogistics.identity.application.service.UserService;
import com.smartlogistics.identity.domain.exception.DuplicateEmailException;
import com.smartlogistics.identity.domain.repository.UserRepository;
import com.smartlogistics.security.Roles;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * Hic kullanici yokken ilk yoneticiyi ortam degiskenlerinden olusturur (IDENTITY_BOOTSTRAP_ADMIN_EMAIL/PASSWORD).
 * Repoda sabit kimlik bilgisi yoktur. Kullanici varsa hicbir sey yapmaz (idempotent). Parola politikayi saglamiyorsa
 * uygulama acik bir mesajla baslamaz.
 */
@Component
class BootstrapAdminInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BootstrapAdminInitializer.class);

    private final IdentityProperties properties;
    private final UserRepository users;
    private final UserService userService;

    BootstrapAdminInitializer(IdentityProperties properties, UserRepository users, UserService userService) {
        this.properties = properties;
        this.users = users;
        this.userService = userService;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (users.count() > 0) {
            return;
        }
        String email = properties.bootstrapAdmin().email();
        String password = properties.bootstrapAdmin().password();
        if (email == null || email.isBlank() || password == null || password.isBlank()) {
            log.warn("No users exist and no bootstrap admin is configured; set IDENTITY_BOOTSTRAP_ADMIN_EMAIL and "
                    + "IDENTITY_BOOTSTRAP_ADMIN_PASSWORD to create the first administrator");
            return;
        }
        try {
            userService.create(email, "Administrator", password, Set.of(Roles.ADMIN), null);
            log.info("Bootstrap administrator created");
        } catch (DuplicateEmailException e) {
            log.info("Bootstrap administrator already exists (created concurrently)");
        }
    }
}
