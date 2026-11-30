package ru.itmo.courses.file.adapter;

import org.springframework.context.annotation.*;

import ru.itmo.courses.events.application.EventOutbox;
import ru.itmo.courses.file.application.*;

@Configuration
public class FileConfiguration {
    @Bean
    FileService files(
            FileStore store,
            EventOutbox events,
            FileContentStore content,
            org.springframework.transaction.PlatformTransactionManager manager) {
        return ru.itmo.courses.common.security.UseCaseTransactions.wrap(
                new FileService(store, events, content), manager, "upload", "delete");
    }
}
