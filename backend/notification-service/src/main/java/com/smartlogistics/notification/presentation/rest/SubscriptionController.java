package com.smartlogistics.notification.presentation.rest;

import com.smartlogistics.notification.application.service.NotificationService;
import com.smartlogistics.notification.presentation.request.SubscriptionRequest;
import com.smartlogistics.notification.presentation.response.SubscriptionResponse;
import com.smartlogistics.security.CurrentUser;
import com.smartlogistics.security.Permissions;
import com.smartlogistics.security.RequiresPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/notifications/subscriptions")
@Tag(name = "Notification subscriptions")
public class SubscriptionController {

    private final NotificationService service;

    public SubscriptionController(NotificationService service) {
        this.service = service;
    }

    @GetMapping
    @RequiresPermission(Permissions.NOTIFICATION_MANAGE)
    @Operation(summary = "Abonelik listesi")
    public List<SubscriptionResponse> list() {
        return service.subscriptions().stream().map(SubscriptionResponse::from).toList();
    }

    @PostMapping
    @RequiresPermission(Permissions.NOTIFICATION_MANAGE)
    @Operation(summary = "Abonelik olustur", description = "storeId bos ise tum magazalarin event'leri. Ayni abonelik 409.")
    public ResponseEntity<SubscriptionResponse> create(@Valid @RequestBody SubscriptionRequest request) {
        SubscriptionResponse created = SubscriptionResponse.from(service.subscribe(request.channel(), request.target(),
                request.eventType(), request.storeId(), CurrentUser.require().actor()));
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @DeleteMapping("/{id}")
    @RequiresPermission(Permissions.NOTIFICATION_MANAGE)
    @Operation(summary = "Aboneligi sil")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        service.unsubscribe(id);
        return ResponseEntity.noContent().build();
    }
}
