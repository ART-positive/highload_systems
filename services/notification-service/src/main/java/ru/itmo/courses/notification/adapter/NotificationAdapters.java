package ru.itmo.courses.notification.adapter;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import ru.itmo.courses.notification.application.*;

import java.util.Optional;

@Configuration
public class NotificationAdapters {
    @Bean
    MailDelivery mailDelivery(
            JavaMailSender sender,
            @Value("${app.mail-from:courses@example.org}") String from,
            @Value("${app.mail-redirect-to:}") String redirectTo) {
        return delivery(sender, from, redirectTo);
    }

    @Bean
    MailDelivery mailpitDelivery(
            @Value("${app.mailpit.host:localhost}") String host,
            @Value("${app.mailpit.port:1025}") int port,
            @Value("${app.mail-from:courses@example.org}") String from,
            @Value("${app.mail-redirect-to:}") String redirectTo) {
        var sender = new JavaMailSenderImpl();
        sender.setHost(host);
        sender.setPort(port);
        var properties = sender.getJavaMailProperties();
        properties.setProperty("mail.smtp.connectiontimeout", "3000");
        properties.setProperty("mail.smtp.timeout", "3000");
        properties.setProperty("mail.smtp.writetimeout", "3000");
        return delivery(sender, from, redirectTo);
    }

    private MailDelivery delivery(JavaMailSender sender, String from, String redirectTo) {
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
    NotificationService notifications(
            NotificationStore store,
            @Qualifier("mailDelivery") MailDelivery mail,
            @Qualifier("mailpitDelivery") MailDelivery mailpit,
            @Value("${app.mailpit.enabled:false}") boolean copyEnabled) {
        return new NotificationService(
                store, mail, copyEnabled ? Optional.of(mailpit) : Optional.empty());
    }
}
