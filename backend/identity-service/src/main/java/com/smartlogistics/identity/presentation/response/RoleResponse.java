package com.smartlogistics.identity.presentation.response;

import com.smartlogistics.identity.domain.model.RoleInfo;

import java.util.Set;

public record RoleResponse(String name, String description, Set<String> permissions) {

    public static RoleResponse from(RoleInfo r) {
        return new RoleResponse(r.name(), r.description(), r.permissions());
    }
}
