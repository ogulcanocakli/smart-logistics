package com.smartlogistics.identity.presentation.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.Set;
import java.util.UUID;

public record CreateUserRequest(@NotBlank @Size(max = 254) String email, @NotBlank @Size(max = 200) String displayName,
                                @NotBlank @Size(max = 256) String password, @NotEmpty Set<@NotBlank String> roles,
                                UUID storeId) {
}
