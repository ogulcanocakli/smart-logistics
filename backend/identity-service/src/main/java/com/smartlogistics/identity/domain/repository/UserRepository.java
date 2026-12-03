package com.smartlogistics.identity.domain.repository;

import com.smartlogistics.identity.domain.model.User;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface UserRepository {

    /** E-posta benzersizligi (buyuk/kucuk harf duyarsiz) ihlalinde DuplicateKeyException. */
    void insert(User user);

    Optional<User> findById(UUID id);

    Optional<User> findByEmail(String email);

    long count();

    PageResult<User> search(Boolean active, String role, PageQuery pageQuery);

    /** ADMIN rolune sahip, aktif kullanici sayisi (son yoneticiyi koruma icin). */
    long countActiveAdmins();

    void replaceRoles(UUID userId, Set<String> roles, UUID storeId, Instant now);

    void setActive(UUID userId, boolean active, Instant now);

    void setPasswordHash(UUID userId, String passwordHash, Instant now);

    /**
     * Basarisiz giris sayacini ATOMIK artirir ve esik asildiysa hesabi kilitler.
     *
     * @return guncel basarisiz deneme sayisi
     */
    int registerFailedLogin(UUID userId, int maxAttempts, Instant lockedUntil, Instant now);

    void registerSuccessfulLogin(UUID userId, Instant now);

    void unlock(UUID userId, Instant now);
}
