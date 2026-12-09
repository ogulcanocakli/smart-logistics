package com.smartlogistics.messaging;

import java.util.UUID;

/**
 * Inbox kaydi tutmadan isi dogrudan calistirir. YALNIZCA islemi dogal olarak idempotent olan tuketiciler icindir
 * (ornegin surum/derece korumali upsert projection'lari): ayni event ikinci kez gelirse sonuc degismemelidir.
 */
public class DirectEventProcessing implements EventProcessing {

    @Override
    public boolean process(String consumer, UUID eventId, String eventType, Runnable work) {
        work.run();
        return true;
    }
}
