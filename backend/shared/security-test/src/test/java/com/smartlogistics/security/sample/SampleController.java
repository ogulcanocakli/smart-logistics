package com.smartlogistics.security.sample;

import com.smartlogistics.security.AuthenticatedUser;
import com.smartlogistics.security.CurrentUser;
import com.smartlogistics.security.Permissions;
import com.smartlogistics.security.RequiresPermission;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/sample")
public class SampleController {

    @GetMapping("/products")
    @RequiresPermission(Permissions.PRODUCT_READ)
    public Map<String, String> read() {
        return Map.of("ok", "read");
    }

    @PostMapping("/products")
    @RequiresPermission(Permissions.PRODUCT_WRITE)
    public Map<String, String> write() {
        return Map.of("ok", "write");
    }

    @GetMapping("/me")
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> me() {
        AuthenticatedUser user = CurrentUser.require();
        return Map.of("userId", user.userId(), "email", String.valueOf(user.email()), "roles", user.roles(),
                "permissions", user.permissions(), "storeId", String.valueOf(user.storeId()),
                "actor", user.actor());
    }

    public record Body(@NotBlank String name) {
    }

    /** Dogrulamali govde: yetkisiz kullanici 400 degil 403 almali (kontrol arguman cozumunden once). */
    @PostMapping("/validated")
    @RequiresPermission(Permissions.PRODUCT_WRITE)
    public Map<String, String> validated(@Valid @RequestBody Body body) {
        return Map.of("name", body.name());
    }

    /** UUID yol parametresi: gecersiz deger yetkisiz kullaniciya 400 olarak sizmamali. */
    @GetMapping("/items/{id}")
    @RequiresPermission(Permissions.PRODUCT_READ)
    public Map<String, String> item(@PathVariable UUID id) {
        return Map.of("id", id.toString());
    }
}
