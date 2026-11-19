package ru.itmo.courses.notification.adapter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import ru.itmo.courses.notification.application.NotificationStore.PendingMail;

import java.util.UUID;

class NotificationAdaptersTest {
    @Test
    void sendsToOriginalRecipientWhenRedirectIsDisabled() {
        var sender = mock(JavaMailSender.class);
        var delivery = new NotificationAdapters().mailDelivery(sender, "courses@example.org", "");
        delivery.send(
                new PendingMail(
                        UUID.randomUUID(),
                        "student@example.org",
                        "ENROLLED",
                        "Зачислен",
                        false,
                        false));

        var message = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(sender).send(message.capture());
        assertThat(message.getValue().getTo()).containsExactly("student@example.org");
        assertThat(message.getValue().getText()).isEqualTo("Зачислен");
    }

    @Test
    void redirectsMailAndPreservesOriginalRecipientInBody() {
        var sender = mock(JavaMailSender.class);
        var delivery =
                new NotificationAdapters()
                        .mailDelivery(sender, "courses@example.org", " demo@example.org ");
        delivery.send(
                new PendingMail(
                        UUID.randomUUID(),
                        "student@example.org",
                        "ENROLLED",
                        "Зачислен",
                        false,
                        false));

        var message = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(sender).send(message.capture());
        assertThat(message.getValue().getTo()).containsExactly("demo@example.org");
        assertThat(message.getValue().getText()).contains("student@example.org", "Зачислен");
        assertThat(message.getValue().getSubject()).isEqualTo("ENROLLED");
        assertThat(message.getValue().getFrom()).isEqualTo("courses@example.org");
    }
}
