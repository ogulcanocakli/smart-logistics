package com.smartlogistics.notification.infrastructure.email;

import com.smartlogistics.notification.application.port.EmailSender;
import com.smartlogistics.notification.application.service.NotificationProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Mock e-posta adaptoru: gercek e-posta GONDERMEZ. Mesajlari bellekte (son 100) tutar ve alici maskelenmis olarak
 * loglar (icerik/tam adres loglanmaz). {@code notification.email.mock.failing-domains} icindeki alan adlarina
 * gonderim her zaman basarisiz olur: retry ve DLQ akisini denemek icin deterministik bir yol.
 */
@Component
public class MockEmailSender implements EmailSender {

    private static final Logger log = LoggerFactory.getLogger(MockEmailSender.class);
    private static final int KEEP = 100;

    private final List<String> failingDomains;
    private final List<EmailMessage> sent = new ArrayList<>();

    public MockEmailSender(NotificationProperties properties) {
        this.failingDomains = properties.email().mock().failingDomains().stream()
                .map(d -> d.trim().toLowerCase(Locale.ROOT)).filter(d -> !d.isEmpty()).toList();
    }

    @Override
    public void send(EmailMessage message) {
        String domain = message.to().substring(message.to().lastIndexOf('@') + 1).toLowerCase(Locale.ROOT);
        if (failingDomains.contains(domain)) {
            throw new EmailDeliveryException("Mock SMTP server rejected the message for domain " + domain);
        }
        synchronized (sent) {
            sent.add(message);
            if (sent.size() > KEEP) {
                sent.remove(0);
            }
        }
        log.info("Mock email sent notificationId={} to={} subjectLength={}", message.notificationId(),
                mask(message.to()), message.subject().length());
    }

    /** Test/yerel inceleme icin: gonderilen mesajlarin kopyasi. */
    public List<EmailMessage> sentMessages() {
        synchronized (sent) {
            return List.copyOf(sent);
        }
    }

    static String mask(String email) {
        int at = email.lastIndexOf('@');
        return at <= 1 ? "***" + email.substring(Math.max(at, 0)) : email.charAt(0) + "***" + email.substring(at);
    }
}
