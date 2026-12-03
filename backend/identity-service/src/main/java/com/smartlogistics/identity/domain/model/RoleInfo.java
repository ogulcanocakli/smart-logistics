package com.smartlogistics.identity.domain.model;

import java.util.Set;

/** Rol ve sahip oldugu izinler. */
public record RoleInfo(String name, String description, Set<String> permissions) {
}
