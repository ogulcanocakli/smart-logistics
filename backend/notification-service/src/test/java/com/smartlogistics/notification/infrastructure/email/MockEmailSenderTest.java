package com.smartlogistics.notification.infrastructure.email;

import com.smartlogistics.notification.application.port.EmailSender;
import com.smartlogistics.notification.application.port.EmailSender.EmailDeliveryException;
import com.smartlogistics.notification.application.service.NotificationProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(OutputCaptureExtension.class)
class MockEmailSenderTest {

    private MockEmailSender sender(String... failing) {
        return new MockEmailSender(new NotificationProperties(null, null,
                new NotificationProperties.Email("noreply@x.local", new NotificationProperties.Email.Mock(List.of(failing)))));
    }

    private static EmailSender.EmailMessage message(String to) {
        return new EmailSender.EmailMessage(UUID.randomUUID(), to, "Order ORD-1 shipped", "secret body text");
    }

    @Test
    void recordsSentMessagesAndNeverLogsTheFullAddressOrContent(CapturedOutput output) {
        MockEmailSender sender = sender("fail.example");

        sender.send(message("jane.doe@example.com"));

        assertThat(sender.sentMessages()).singleElement().satisfies(m -> assertThat(m.to()).isEqualTo("jane.doe@example.com"));
        assertThat(output.getAll()).contains("j***@example.com").doesNotContain("jane.doe").doesNotContain("secret body text");
    }

    @Test
    void failingDomainsAreRejectedCaseInsensitively() {
        MockEmailSender sender = sender("Fail.Example");

        assertThatThrownBy(() -> sender.send(message("user@FAIL.example"))).isInstanceOf(EmailDeliveryException.class);
        assertThat(sender.sentMessages()).isEmpty();
    }

    @Test
    void onlyTheMostRecentHundredMessagesAreKept() {
        MockEmailSender sender = sender();
        for (int i = 0; i < 130; i++) {
            sender.send(message("u" + i + "@example.com"));
        }

        assertThat(sender.sentMessages()).hasSize(100);
        assertThat(sender.sentMessages().get(0).to()).isEqualTo("u30@example.com");
    }

    @Test
    void maskingHandlesTinyAddresses() {
        assertThat(MockEmailSender.mask("a@b.co")).isEqualTo("***@b.co");
    }
}
