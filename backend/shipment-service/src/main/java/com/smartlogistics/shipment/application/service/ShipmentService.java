package com.smartlogistics.shipment.application.service;

import com.smartlogistics.shipment.application.command.DeliverCommand;
import com.smartlogistics.shipment.application.command.DispatchCommand;
import com.smartlogistics.shipment.application.command.TrackingEventCommand;
import com.smartlogistics.shipment.application.port.ShipmentEventPublisher;
import com.smartlogistics.shipment.domain.exception.InvalidShipmentTransitionException;
import com.smartlogistics.shipment.domain.exception.ShipmentNotFoundException;
import com.smartlogistics.shipment.domain.exception.ShipmentNotInTransitException;
import com.smartlogistics.shipment.domain.exception.TrackingStoreUnavailableException;
import com.smartlogistics.shipment.domain.model.DeliveryDocument;
import com.smartlogistics.shipment.domain.model.Shipment;
import com.smartlogistics.shipment.domain.model.ShipmentStatus;
import com.smartlogistics.shipment.domain.model.TimelineEntry;
import com.smartlogistics.shipment.domain.model.TrackingEvent;
import com.smartlogistics.shipment.domain.repository.DeliveryDocumentStore;
import com.smartlogistics.shipment.domain.repository.PageQuery;
import com.smartlogistics.shipment.domain.repository.PageResult;
import com.smartlogistics.shipment.domain.repository.ShipmentRepository;
import com.smartlogistics.shipment.domain.repository.TrackingEventStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Sevkiyat API'sinin is mantigi: sevk, teslim, takip noktasi ve birlesik takip gorunumu.
 *
 * <p>Veri sinirlari (ADR-009): durum ve gecmis PostgreSQL'de (tek dogruluk kaynagi). MongoDB yalnizca esnek takip
 * noktalari ve teslimat belgesi icindir; yasam dongusu verisi iki veritabanina cift yazilmaz.
 */
@Service
public class ShipmentService {

    private static final Logger log = LoggerFactory.getLogger(ShipmentService.class);

    public static final String ACTOR_API = "api";
    static final Pattern TRACKING_TYPE = Pattern.compile("^[A-Z][A-Z0-9_]{1,63}$");
    static final Pattern ATTRIBUTE_KEY = Pattern.compile("^[A-Za-z][A-Za-z0-9_]{0,63}$");
    static final int MAX_ATTRIBUTES = 20;
    static final int MAX_TEXT = 500;
    private static final Duration FUTURE_TOLERANCE = Duration.ofMinutes(5);

    private final ShipmentRepository shipments;
    private final TrackingEventStore tracking;
    private final DeliveryDocumentStore documents;
    private final ShipmentEventPublisher events;
    private final TransactionTemplate tx;
    private final Clock clock;

    public ShipmentService(ShipmentRepository shipments, TrackingEventStore tracking, DeliveryDocumentStore documents,
                           ShipmentEventPublisher events, PlatformTransactionManager txManager, Clock clock) {
        this.shipments = shipments;
        this.tracking = tracking;
        this.documents = documents;
        this.events = events;
        this.tx = new TransactionTemplate(txManager);
        this.clock = clock;
    }

    public Shipment get(UUID id) {
        return shipments.findById(id).orElseThrow(() -> new ShipmentNotFoundException(id));
    }

    public PageResult<Shipment> search(ShipmentStatus status, UUID orderId, UUID storeId, PageQuery pageQuery) {
        return shipments.search(status, orderId, storeId, pageQuery);
    }

    /**
     * READY -> DISPATCHED. Idempotent: zaten DISPATCHED ise degisiklik yapmaz. READY degilse (siparis henuz
     * hazirlanmadiysa) 409.
     */
    public Shipment dispatch(UUID id, DispatchCommand cmd, String actor) {
        return tx.execute(status -> {
            Shipment shipment = get(id);
            if (shipment.getStatus() == ShipmentStatus.DISPATCHED) {
                return shipment;
            }
            shipment.dispatch(cmd.carrier(), cmd.vehiclePlate(), cmd.driverName(), cmd.packageCount(), actor,
                    Instant.now(clock));
            shipments.update(shipment);
            events.shipmentDispatched(shipment);
            log.info("Shipment {} dispatched with {}", shipment.getShipmentNumber(), shipment.getCarrier());
            return shipment;
        });
    }

    /**
     * DISPATCHED -> DELIVERED. Idempotent: zaten DELIVERED ise degisiklik yapmaz.
     *
     * <p>Teslimat belgesi (MongoDB) durum guncellemesinden ONCE yazilir: MongoDB erisilemezse istek basarisiz olur ve
     * durum degismez. PostgreSQL commit'i sonradan basarisiz olursa belge yetim kalir; upsert oldugu icin yeniden
     * denemede ezilir ve sevkiyat DELIVERED olmadikca hicbir yerde gosterilmez.
     */
    public Shipment deliver(UUID id, DeliverCommand cmd, String actor) {
        return tx.execute(status -> {
            Shipment shipment = get(id);
            if (shipment.getStatus() == ShipmentStatus.DELIVERED) {
                return shipment;
            }
            if (shipment.getStatus() != ShipmentStatus.DISPATCHED) {
                throw new InvalidShipmentTransitionException(id, shipment.getStatus(), ShipmentStatus.DELIVERED);
            }
            Instant now = Instant.now(clock);
            String receivedBy = cmd.receivedBy() == null ? null : cmd.receivedBy().trim();
            if (receivedBy == null || receivedBy.isEmpty()) {
                throw new IllegalArgumentException("receivedBy must not be blank");
            }
            documents.save(new DeliveryDocument(id, shipment.getOrderId(), receivedBy, trimToNull(cmd.notes()), now, now));
            shipment.deliver(receivedBy, actor, now);
            shipments.update(shipment);
            events.shipmentDelivered(shipment);
            log.info("Shipment {} delivered to {}", shipment.getShipmentNumber(), receivedBy);
            return shipment;
        });
    }

    /** Yolda (DISPATCHED) olan sevkiyata serbest alanli takip noktasi ekler (yalnizca MongoDB'ye yazilir). */
    public TrackingEvent addTrackingEvent(UUID id, TrackingEventCommand cmd) {
        Shipment shipment = get(id);
        if (shipment.getStatus() != ShipmentStatus.DISPATCHED) {
            throw new ShipmentNotInTransitException(id, shipment.getStatus());
        }
        Instant now = Instant.now(clock);
        Instant occurredAt = cmd.occurredAt() == null ? now : cmd.occurredAt();
        if (occurredAt.isAfter(now.plus(FUTURE_TOLERANCE))) {
            throw new IllegalArgumentException("occurredAt must not be in the future");
        }
        TrackingEvent event = new TrackingEvent(UUID.randomUUID(), validType(cmd.type()), occurredAt,
                limited(cmd.location(), 200, "location"), limited(cmd.description(), MAX_TEXT, "description"),
                validAttributes(cmd.attributes()));
        tracking.append(id, event);
        return event;
    }

    /**
     * Birlesik zaman cizelgesi: yasam dongusu (PostgreSQL) + takip noktalari (MongoDB), zamana gore sirali.
     * MongoDB tamamlayici veridir: erisilemezse istek basarisiz OLMAZ; yetkili yasam dongusu verisi {@code degraded}
     * isaretiyle doner.
     */
    public ShipmentTimeline timeline(UUID id) {
        Shipment shipment = get(id);
        List<TimelineEntry> entries = new ArrayList<>();
        shipment.getHistory().forEach(c -> entries.add(new TimelineEntry(TimelineEntry.Source.LIFECYCLE,
                lifecycleType(c.to()), c.occurredAt(), null, c.reason(), c.actor(), Map.of())));
        boolean degraded = false;
        DeliveryDocument document = null;
        try {
            tracking.findAll(id).forEach(e -> entries.add(new TimelineEntry(TimelineEntry.Source.TRACKING, e.type(),
                    e.occurredAt(), e.location(), e.description(), null, e.attributes())));
            if (shipment.getStatus() == ShipmentStatus.DELIVERED) {
                document = documents.find(id).orElse(null);
            }
        } catch (TrackingStoreUnavailableException e) {
            log.warn("Tracking store unavailable; returning the lifecycle timeline only for shipment {}", id);
            degraded = true;
        }
        entries.sort(Comparator.comparing(TimelineEntry::occurredAt));
        return new ShipmentTimeline(id, shipment.getStatus(), entries, document, degraded);
    }

    static String lifecycleType(ShipmentStatus status) {
        return switch (status) {
            case CREATED -> "SHIPMENT_CREATED";
            case READY -> "READY_FOR_DISPATCH";
            case DISPATCHED -> "DISPATCHED";
            case DELIVERED -> "DELIVERED";
            case CANCELLED -> "CANCELLED";
        };
    }

    // ------------------------------------------------------------------ dogrulama

    private static String validType(String type) {
        if (type == null || !TRACKING_TYPE.matcher(type).matches()) {
            throw new IllegalArgumentException("type must match " + TRACKING_TYPE.pattern()
                    + " (upper case, e.g. CHECKPOINT)");
        }
        return type;
    }

    /** Serbest alanlar yalnizca duz (String/Number/Boolean) degerler ve guvenli anahtarlardir; ic ice nesne yok. */
    static Map<String, Object> validAttributes(Map<String, Object> attributes) {
        if (attributes == null || attributes.isEmpty()) {
            return Map.of();
        }
        if (attributes.size() > MAX_ATTRIBUTES) {
            throw new IllegalArgumentException("At most " + MAX_ATTRIBUTES + " attributes are allowed");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        attributes.forEach((key, value) -> {
            if (key == null || !ATTRIBUTE_KEY.matcher(key).matches()) {
                throw new IllegalArgumentException("Invalid attribute name '" + key + "' (letters, digits, underscore)");
            }
            if (value instanceof String s) {
                if (s.length() > MAX_TEXT) {
                    throw new IllegalArgumentException("Attribute '" + key + "' is longer than " + MAX_TEXT);
                }
            } else if (!(value instanceof Number) && !(value instanceof Boolean)) {
                throw new IllegalArgumentException("Attribute '" + key + "' must be a string, number or boolean");
            }
            result.put(key, value);
        });
        return result;
    }

    private static String limited(String value, int max, String field) {
        String v = trimToNull(value);
        if (v != null && v.length() > max) {
            throw new IllegalArgumentException(field + " must be at most " + max + " characters");
        }
        return v;
    }

    private static String trimToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
