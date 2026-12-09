package com.smartlogistics.messaging;

import java.util.UUID;

/**
 * Bir event'in islenme biciminin soyutlamasi. {@link InboxProcessor} (PostgreSQL inbox; "islendi" kaydi ve is etkisi tek
 * transaction'da) veya {@link DirectEventProcessing} (dogal olarak idempotent tuketiciler, ornegin arama projection'lari).
 */
public interface EventProcessing {

    /** @return true: event islendi; false: tekrar, work calistirilmadi. */
    boolean process(String consumer, UUID eventId, String eventType, Runnable work);
}
