package com.smartlogistics.identity.application;

import com.smartlogistics.identity.application.service.PasswordPolicy;
import com.smartlogistics.identity.domain.exception.WeakPasswordException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PasswordPolicyTest {

    @Test
    void acceptsAStrongPassword() {
        assertThat(PasswordPolicy.violations("Tr4nsport-Hub-2026", "ali@example.com")).isEmpty();
    }

    @Test
    void rejectsShortPasswords() {
        assertThat(PasswordPolicy.violations("Abc12345678", "a@b.co")).anyMatch(v -> v.contains("at least 12"));
    }

    @Test
    void requiresALetterAndADigit() {
        assertThat(PasswordPolicy.violations("abcdefghijklmnop", "a@b.co")).anyMatch(v -> v.contains("digit"));
        assertThat(PasswordPolicy.violations("1357924680135792", "a@b.co")).anyMatch(v -> v.contains("letter"));
    }

    @Test
    void rejectsPasswordsLongerThanBcryptCanHash() {
        // BCrypt 72 bayttan fazlasini SESSIZCE kirpar: iki farkli uzun parola ayni hash'e inebilir.
        String tooLong = "A1" + "x".repeat(71);
        assertThat(PasswordPolicy.violations(tooLong, "a@b.co")).anyMatch(v -> v.contains("72 bytes"));
        assertThat(PasswordPolicy.violations("A1" + "xy".repeat(35), "a@b.co")).noneMatch(v -> v.contains("72 bytes"));
    }

    @Test
    void countsBytesNotCharacters() {
        // 'ğ' UTF-8'de 2 bayt: 40 karakter = 80 bayt
        assertThat(PasswordPolicy.violations("A1" + "ğ".repeat(38), "a@b.co")).anyMatch(v -> v.contains("72 bytes"));
    }

    @Test
    void rejectsWeakPatternsRepeatedCharactersAndTheEmailName() {
        assertThat(PasswordPolicy.violations("MyPassword-2026x", "a@b.co")).anyMatch(v -> v.contains("weak pattern"));
        assertThat(PasswordPolicy.violations("qwertyuiop-2026", "a@b.co")).anyMatch(v -> v.contains("weak pattern"));
        assertThat(PasswordPolicy.violations("aaaaaaaaaaaa1111", "a@b.co")).anyMatch(v -> v.contains("repeated"));
        assertThat(PasswordPolicy.violations("Seyhan-Logistics-77", "seyhan@example.com"))
                .anyMatch(v -> v.contains("email name"));
    }

    @Test
    void requireValidThrowsWithoutEchoingThePassword() {
        assertThatThrownBy(() -> PasswordPolicy.requireValid("short1", "a@b.co")).isInstanceOf(WeakPasswordException.class)
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("short1"));
        assertThatThrownBy(() -> PasswordPolicy.requireValid(null, "a@b.co")).isInstanceOf(WeakPasswordException.class);
    }
}
