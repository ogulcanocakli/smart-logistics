package com.smartlogistics.identity.presentation.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.util.Set;
import java.util.UUID;

public record UpdateRolesRequest(@NotEmpty Set<@NotBlank String> roles, UUID storeId) {
}
