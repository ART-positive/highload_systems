package ru.itmo.courses.notification.adapter;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import ru.itmo.courses.notification.application.*;

@Configuration
public class NotificationAdapters {
    @Bean
    MailDelivery mailDelivery(
            JavaMailSender sender,
            @Value("${app.mail-from:courses@example.org}") String from,
            @Value("${app.mail-redirect-to:}") String redirectTo) {
        return notification -> {
            var mail = new SimpleMailMessage();
            mail.setFrom(from);
            mail.setTo(redirectTo.isBlank() ? notification.email() : redirectTo.strip());
            mail.setSubject(notification.type());
            mail.setText(
                    redirectTo.isBlank()
                            ? notification.message()
                            : "Получатель в системе: "
                                    + notification.email()
                                    + "\n\n"
                                    + notification.message());
            sender.send(mail);
        };
    }

    @Bean
    NotificationService notifications(NotificationStore store, MailDelivery mail) {
        return new NotificationService(store, mail);
    }
}
