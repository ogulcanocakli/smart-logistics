package com.smartlogistics.security;

import java.util.Set;
import java.util.UUID;

/**
 * JWT'den cikarilan kullanici. {@code storeId} doluysa kullanici yalnizca o magazanin verisine erisebilir
 * (satir bazli yetki; ornegin STORE_OPERATOR).
 */
public record AuthenticatedUser(String userId, String email, Set<String> roles, Set<String> permissions,
                                UUID storeId) {

    /** Denetim kayitlarinda (durum gecmisi vb.) kullanilacak kimlik. */
    public String actor() {
        return email != null && !email.isBlank() ? email : "user:" + userId;
    }

    public boolean isStoreScoped() {
        return storeId != null;
    }
}
