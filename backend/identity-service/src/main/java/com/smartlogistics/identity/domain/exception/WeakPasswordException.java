package com.smartlogistics.identity.domain.exception;

import java.util.List;

/** Parola politikasini saglamiyor. Mesajlar parolanin kendisini icermez. */
public class WeakPasswordException extends RuntimeException {

    private final List<String> violations;

    public WeakPasswordException(List<String> violations) {
        super("Password does not meet the policy: " + String.join("; ", violations));
        this.violations = violations;
    }

    public List<String> getViolations() {
        return violations;
    }
}
