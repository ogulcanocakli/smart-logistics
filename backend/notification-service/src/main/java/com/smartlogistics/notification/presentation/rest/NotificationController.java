package com.smartlogistics.notification.presentation.rest;

import com.smartlogistics.notification.application.service.NotificationService;
import com.smartlogistics.notification.application.service.NotificationTemplates;
import com.smartlogistics.notification.domain.model.NotificationStatus;
import com.smartlogistics.notification.domain.repository.PageQuery;
import com.smartlogistics.notification.presentation.request.ManualNotificationRequest;
import com.smartlogistics.notification.presentation.response.NotificationResponse;
import com.smartlogistics.notification.presentation.response.PageResponse;
import com.smartlogistics.notification.presentation.response.TemplateResponse;
import com.smartlogistics.security.CurrentUser;
import com.smartlogistics.security.Permissions;
import com.smartlogistics.security.RequiresPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/notifications")
@Tag(name = "Notifications")
public class NotificationController {

    private final NotificationService service;

    public NotificationController(NotificationService service) {
        this.service = service;
    }

    @GetMapping
    @RequiresPermission(Permissions.NOTIFICATION_MANAGE)
    @Operation(summary = "Bildirim gorevleri (durum/event turu filtreli, sayfali)")
    public PageResponse<NotificationResponse> list(@RequestParam(required = false) NotificationStatus status,
                                                   @RequestParam(required = false) String eventType,
                                                   @RequestParam(defaultValue = "0") int page,
                                                   @RequestParam(defaultValue = "20") int size) {
        return PageResponse.from(service.search(status, eventType, new PageQuery(page, size))
                .map(NotificationResponse::from));
    }

    @GetMapping("/{id}")
    @RequiresPermission(Permissions.NOTIFICATION_MANAGE)
    @Operation(summary = "Bildirim gorevi detayi")
    public NotificationResponse get(@PathVariable UUID id) {
        return NotificationResponse.from(service.get(id));
    }

    @PostMapping
    @RequiresPermission(Permissions.NOTIFICATION_MANAGE)
    @Operation(summary = "Elle e-posta gorevi kuyruga al",
            description = "202 Accepted: gorev PENDING olusur, relay RabbitMQ'ya aktarir, worker mock adaptorle gonderir.")
    public ResponseEntity<NotificationResponse> enqueue(@Valid @RequestBody ManualNotificationRequest request) {
        NotificationResponse created = NotificationResponse.from(
                service.enqueueManual(request.recipient(), request.subject(), request.body()));
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.accepted().location(location).body(created);
    }

    @PostMapping("/{id}/retry")
    @RequiresPermission(Permissions.NOTIFICATION_MANAGE)
    @Operation(summary = "Basarisiz (FAILED) gorevi yeniden kuyruga al", description = "FAILED degilse 409.")
    public ResponseEntity<NotificationResponse> retry(@PathVariable UUID id) {
        return ResponseEntity.accepted().body(NotificationResponse.from(service.retry(id)));
    }

    @GetMapping("/templates")
    @RequiresPermission(Permissions.NOTIFICATION_MANAGE)
    @Operation(summary = "Desteklenen event turleri ve konu sablonlari (salt okunur)")
    public List<TemplateResponse> templates() {
        return NotificationTemplates.subjects().entrySet().stream()
                .map(e -> new TemplateResponse(e.getKey(), e.getValue())).sorted(
                        java.util.Comparator.comparing(TemplateResponse::eventType)).toList();
    }

    // ------------------------------------------------------------------ gelen kutusu (kendi bildirimleri)

    @GetMapping("/inbox")
    @RequiresPermission(Permissions.NOTIFICATION_INBOX)
    @Operation(summary = "Uygulama ici gelen kutum")
    public PageResponse<NotificationResponse> inbox(@RequestParam(defaultValue = "false") boolean unreadOnly,
                                                    @RequestParam(defaultValue = "0") int page,
                                                    @RequestParam(defaultValue = "20") int size) {
        return PageResponse.from(service.inbox(CurrentUser.require().userId(), unreadOnly, new PageQuery(page, size))
                .map(NotificationResponse::from));
    }

    @PostMapping("/inbox/{id}/read")
    @RequiresPermission(Permissions.NOTIFICATION_INBOX)
    @Operation(summary = "Kendi bildirimimi okundu isaretle (baskasininki 404)")
    public ResponseEntity<Void> markRead(@PathVariable UUID id) {
        service.markRead(id, CurrentUser.require().userId());
        return ResponseEntity.noContent().build();
    }
}
