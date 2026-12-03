package com.smartlogistics.identity.application.service;

import com.smartlogistics.identity.domain.exception.WeakPasswordException;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Parola politikasi: en az 12 karakter, harf ve rakam icermeli, BCrypt'in 72 bayt sinirini asmamali (aksi halde
 * fazlasi SESSIZCE kirpilir), e-posta adini ve bilinen zayif kaliplari icermemeli.
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 12;
    public static final int MAX_BYTES = 72;
    private static final List<String> WEAK_PARTS = List.of("password", "parola", "qwerty", "12345678", "letmein");

    private PasswordPolicy() {
    }

    public static List<String> violations(String password, String email) {
        List<String> violations = new ArrayList<>();
        if (password == null || password.isEmpty()) {
            return List.of("password is required");
        }
        if (password.codePointCount(0, password.length()) < MIN_LENGTH) {
            violations.add("must be at least " + MIN_LENGTH + " characters");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            violations.add("must be at most " + MAX_BYTES + " bytes");
        }
        if (password.chars().noneMatch(Character::isLetter)) {
            violations.add("must contain a letter");
        }
        if (password.chars().noneMatch(Character::isDigit)) {
            violations.add("must contain a digit");
        }
        if (password.chars().distinct().count() < 5) {
            violations.add("must not be made of a few repeated characters");
        }
        String lower = password.toLowerCase(Locale.ROOT);
        if (WEAK_PARTS.stream().anyMatch(lower::contains)) {
            violations.add("must not contain a common weak pattern");
        }
        if (email != null) {
            String local = email.toLowerCase(Locale.ROOT).split("@")[0];
            if (local.length() >= 4 && lower.contains(local)) {
                violations.add("must not contain the email name");
            }
        }
        return violations;
    }

    public static void requireValid(String password, String email) {
        List<String> violations = violations(password, email);
        if (!violations.isEmpty()) {
            throw new WeakPasswordException(violations);
        }
    }
}
