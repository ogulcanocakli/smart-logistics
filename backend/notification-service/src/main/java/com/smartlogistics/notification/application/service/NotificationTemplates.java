package com.smartlogistics.notification.application.service;

import com.smartlogistics.events.EventTypes;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Bildirim sablonlari (kodda, salt okunur). Icerik yalnizca kendi event alanlarimizdan uretilir; serbest metin
 * (ornegin iptal gerekcesi) temizlenir: satir sonu/kontrol karakterleri e-posta baslik enjeksiyonu icin kaldirilir.
 */
public final class NotificationTemplates {

    public record Rendered(String subject, String body) {
    }

    /** Desteklenen event turleri ve konu sablonlari ({orderNumber} yer tutucusu). */
    private static final Map<String, String> SUBJECTS = new LinkedHashMap<>();

    static {
        SUBJECTS.put(EventTypes.ORDER_CREATED, "Order {orderNumber} received");
        SUBJECTS.put(EventTypes.ORDER_FAILED, "Order {orderNumber} could not be processed");
        SUBJECTS.put(EventTypes.ORDER_CANCELLED, "Order {orderNumber} was cancelled");
        SUBJECTS.put(EventTypes.ORDER_SHIPPED, "Order {orderNumber} is on its way");
        SUBJECTS.put(EventTypes.ORDER_DELIVERED, "Order {orderNumber} was delivered");
    }

    static final int MAX_TEXT = 200;

    private NotificationTemplates() {
    }

    public static Map<String, String> subjects() {
        return Map.copyOf(SUBJECTS);
    }

    public static boolean supports(String eventType) {
        return SUBJECTS.containsKey(eventType);
    }

    public static java.util.Set<String> supportedEventTypes() {
        return java.util.Collections.unmodifiableSet(SUBJECTS.keySet());
    }

    public static Optional<Rendered> render(String eventType, String orderNumber, String reason) {
        String template = SUBJECTS.get(eventType);
        if (template == null) {
            return Optional.empty();
        }
        String number = clean(orderNumber, 40);
        String subject = template.replace("{orderNumber}", number);
        String why = clean(reason, MAX_TEXT);
        String body = switch (eventType) {
            case EventTypes.ORDER_CREATED -> "Order " + number + " was received and stock reservation has started.";
            case EventTypes.ORDER_FAILED -> "Order " + number + " could not be processed."
                    + (why.isEmpty() ? "" : " Reason: " + why + ".");
            case EventTypes.ORDER_CANCELLED -> "Order " + number + " was cancelled."
                    + (why.isEmpty() ? "" : " Reason: " + why + ".");
            case EventTypes.ORDER_SHIPPED -> "Order " + number + " has left the warehouse and is on its way.";
            case EventTypes.ORDER_DELIVERED -> "Order " + number + " was delivered.";
            default -> "";
        };
        return Optional.of(new Rendered(subject, body));
    }

    /** Kontrol karakterlerini (CR/LF dahil) bosluga cevirir, kirpar ve uzunlugu sinirlar. */
    public static String clean(String text, int max) {
        if (text == null) {
            return "";
        }
        String cleaned = text.replaceAll("[\\p{Cntrl}\\p{Cf}]+", " ").trim();
        return cleaned.length() > max ? cleaned.substring(0, max) : cleaned;
    }
}
