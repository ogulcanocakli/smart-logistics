package com.smartlogistics.identity.application.service;

import com.smartlogistics.identity.domain.exception.DuplicateEmailException;
import com.smartlogistics.identity.domain.exception.InvalidRoleAssignmentException;
import com.smartlogistics.identity.domain.exception.LastAdminException;
import com.smartlogistics.identity.domain.exception.UserNotFoundException;
import com.smartlogistics.identity.domain.model.RoleInfo;
import com.smartlogistics.identity.domain.model.User;
import com.smartlogistics.identity.domain.repository.PageQuery;
import com.smartlogistics.identity.domain.repository.PageResult;
import com.smartlogistics.identity.domain.repository.RefreshTokenRepository;
import com.smartlogistics.identity.domain.repository.RoleRepository;
import com.smartlogistics.identity.domain.repository.UserRepository;
import com.smartlogistics.security.Roles;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/** Kullanici yonetimi (yalnizca user:manage izni olanlar). Rol/izin katalogu sabittir; kullanicilara rol atanir. */
@Service
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]{1,64}@[^@\\s]{1,189}\\.[^@\\s]{2,}$");

    private final UserRepository users;
    private final RoleRepository roles;
    private final RefreshTokenRepository tokens;
    private final PasswordEncoder encoder;
    private final TransactionTemplate tx;
    private final Clock clock;

    public UserService(UserRepository users, RoleRepository roles, RefreshTokenRepository tokens,
                       PasswordEncoder encoder, PlatformTransactionManager txManager, Clock clock) {
        this.users = users;
        this.roles = roles;
        this.tokens = tokens;
        this.encoder = encoder;
        this.tx = new TransactionTemplate(txManager);
        this.clock = clock;
    }

    public User create(String rawEmail, String displayName, String password, Set<String> roleNames, UUID storeId) {
        String email = AuthService.normalize(rawEmail);
        if (!EMAIL.matcher(email).matches() || email.length() > 254) {
            throw new IllegalArgumentException("A valid email address is required");
        }
        if (displayName == null || displayName.isBlank() || displayName.length() > 200) {
            throw new IllegalArgumentException("displayName is required (max 200 characters)");
        }
        validateRoles(roleNames, storeId);
        PasswordPolicy.requireValid(password, email);
        if (users.findByEmail(email).isPresent()) {
            throw new DuplicateEmailException();
        }
        Instant now = Instant.now(clock);
        User user = new User(UUID.randomUUID(), email, displayName.trim(), encoder.encode(password), true, storeId, 0,
                null, null, Set.copyOf(roleNames), now, now, 0);
        try {
            tx.executeWithoutResult(status -> users.insert(user));
        } catch (DuplicateKeyException e) {
            throw new DuplicateEmailException();
        }
        log.info("User created userId={} roles={}", user.id(), roleNames);
        return user;
    }

    public User get(UUID id) {
        return users.findById(id).orElseThrow(() -> new UserNotFoundException(id));
    }

    public PageResult<User> search(Boolean active, String role, PageQuery pageQuery) {
        return users.search(active, role, pageQuery);
    }

    public List<RoleInfo> listRoles() {
        return roles.findAll();
    }

    /** Rolleri (ve STORE_OPERATOR icin magazayi) degistirir; kullanicinin tum refresh token'lari iptal edilir. */
    public User updateRoles(UUID id, Set<String> roleNames, UUID storeId) {
        User user = get(id);
        validateRoles(roleNames, storeId);
        if (user.active() && user.roles().contains(Roles.ADMIN) && !roleNames.contains(Roles.ADMIN)
                && users.countActiveAdmins() <= 1) {
            throw new LastAdminException("The last active administrator cannot lose the ADMIN role");
        }
        Instant now = Instant.now(clock);
        tx.executeWithoutResult(status -> {
            users.replaceRoles(id, roleNames, storeId, now);
            tokens.revokeAllForUser(id, "ROLES_CHANGED", now);
        });
        log.info("User roles changed userId={} roles={}", id, roleNames);
        return get(id);
    }

    public User deactivate(UUID id, UUID actorUserId) {
        User user = get(id);
        if (id.equals(actorUserId)) {
            throw new LastAdminException("You cannot deactivate your own account");
        }
        if (user.active() && user.roles().contains(Roles.ADMIN) && users.countActiveAdmins() <= 1) {
            throw new LastAdminException("The last active administrator cannot be deactivated");
        }
        Instant now = Instant.now(clock);
        tx.executeWithoutResult(status -> {
            users.setActive(id, false, now);
            tokens.revokeAllForUser(id, "USER_DEACTIVATED", now);
        });
        log.info("User deactivated userId={}", id);
        return get(id);
    }

    public User activate(UUID id) {
        get(id);
        Instant now = Instant.now(clock);
        users.setActive(id, true, now);
        users.unlock(id, now);
        log.info("User activated userId={}", id);
        return get(id);
    }

    /** Yonetici parola sifirlama: yeni parola politikadan gecmeli; hesap acilir, tum oturumlar kapatilir. */
    public void resetPassword(UUID id, String newPassword) {
        User user = get(id);
        PasswordPolicy.requireValid(newPassword, user.email());
        Instant now = Instant.now(clock);
        tx.executeWithoutResult(status -> {
            users.setPasswordHash(id, encoder.encode(newPassword), now);
            users.unlock(id, now);
            tokens.revokeAllForUser(id, "PASSWORD_RESET", now);
        });
        log.info("Password reset by an administrator userId={}", id);
    }

    /**
     * STORE_OPERATOR magazaya baglidir ve tek rol olmalidir (magaza kapsami satir bazli yetkiyi belirler); diger roller
     * magaza kapsami tasiyamaz. Tum roller katalogda bulunmalidir.
     */
    private void validateRoles(Set<String> roleNames, UUID storeId) {
        if (roleNames == null || roleNames.isEmpty()) {
            throw new InvalidRoleAssignmentException("At least one role is required");
        }
        Set<String> normalized = roleNames.stream().map(r -> r.trim().toUpperCase(Locale.ROOT))
                .collect(java.util.stream.Collectors.toSet());
        if (!normalized.equals(roleNames)) {
            throw new InvalidRoleAssignmentException("Role names must be upper case");
        }
        Set<String> known = roles.existing(roleNames);
        if (!known.equals(roleNames)) {
            Set<String> unknown = new java.util.TreeSet<>(roleNames);
            unknown.removeAll(known);
            throw new InvalidRoleAssignmentException("Unknown role(s): " + unknown);
        }
        if (roleNames.contains(Roles.STORE_OPERATOR)) {
            if (roleNames.size() > 1) {
                throw new InvalidRoleAssignmentException("STORE_OPERATOR cannot be combined with other roles");
            }
            if (storeId == null) {
                throw new InvalidRoleAssignmentException("STORE_OPERATOR requires a storeId");
            }
        } else if (storeId != null) {
            throw new InvalidRoleAssignmentException("storeId is only allowed for STORE_OPERATOR");
        }
    }
}
