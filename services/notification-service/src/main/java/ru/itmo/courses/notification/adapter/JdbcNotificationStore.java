package ru.itmo.courses.notification.adapter;

import lombok.RequiredArgsConstructor;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import ru.itmo.courses.events.domain.IntegrationEvent;
import ru.itmo.courses.notification.application.NotificationStore;
import ru.itmo.courses.notification.domain.Notification;

import java.sql.Timestamp;
import java.util.*;

@Repository
@RequiredArgsConstructor
public class JdbcNotificationStore implements NotificationStore {
    private final JdbcTemplate jdbc;

    @Override
    @Transactional
    public void accept(IntegrationEvent event) {
        int inserted =
                jdbc.update(
                        "INSERT INTO processed_event(id) VALUES(?) ON CONFLICT DO NOTHING",
                        event.eventId());
        if (inserted == 0) return;
        if (event.type().equals("USER_CHANGED")) {
            jdbc.update(
                    """
                    INSERT INTO user_contact(user_id,email,changed_at) VALUES(?,?,?) ON CONFLICT(user_id)
                    DO UPDATE SET email=excluded.email,changed_at=excluded.changed_at WHERE excluded.changed_at>=user_contact.changed_at
                    """,
                    event.recipientId(),
                    event.email(),
                    Timestamp.from(event.occurredAt()));
        } else {
            jdbc.update(
                    "INSERT INTO notification(id,recipient_id,type,message,created_at)"
                            + " VALUES(?,?,?,?,?) ON CONFLICT DO NOTHING",
                    event.eventId(),
                    event.recipientId(),
                    event.type(),
                    event.message(),
                    Timestamp.from(event.occurredAt()));
        }
    }

    @Override
    public List<Notification> list(long userId, long offset, int size) {
        return jdbc.query(
                "SELECT * FROM notification WHERE recipient_id=? ORDER BY created_at DESC,id LIMIT"
                        + " ? OFFSET ?",
                (rs, i) ->
                        new Notification(
                                rs.getObject("id", UUID.class),
                                rs.getLong("recipient_id"),
                                rs.getString("type"),
                                rs.getString("message"),
                                rs.getTimestamp("created_at").toInstant(),
                                rs.getTimestamp("read_at") == null
                                        ? null
                                        : rs.getTimestamp("read_at").toInstant(),
                                rs.getTimestamp("email_sent_at") == null
                                        ? null
                                        : rs.getTimestamp("email_sent_at").toInstant(),
                                rs.getTimestamp("mailpit_sent_at") == null
                                        ? null
                                        : rs.getTimestamp("mailpit_sent_at").toInstant(),
                                rs.getInt("email_attempts")),
                userId,
                size,
                offset);
    }

    @Override
    public boolean markRead(UUID id, long userId) {
        return jdbc.update(
                        "UPDATE notification SET read_at=COALESCE(read_at,now()) WHERE id=? AND"
                                + " recipient_id=?",
                        id,
                        userId)
                > 0;
    }

    @Override
    public List<PendingMail> pendingMail(boolean includeMailpit) {
        return jdbc.query(
                """
                SELECT n.*,c.email FROM notification n JOIN user_contact c ON c.user_id=n.recipient_id
                WHERE (n.email_sent_at IS NULL OR (? AND n.mailpit_sent_at IS NULL))
                  AND n.next_attempt_at<=now() AND c.email IS NOT NULL
                ORDER BY n.created_at LIMIT 20
                """,
                (rs, i) ->
                        new PendingMail(
                                rs.getObject("id", UUID.class),
                                rs.getString("email"),
                                rs.getString("type"),
                                rs.getString("message"),
                                rs.getTimestamp("email_sent_at") != null,
                                rs.getTimestamp("mailpit_sent_at") != null),
                includeMailpit);
    }

    @Override
    public void mailSent(UUID id) {
        jdbc.update("UPDATE notification SET email_sent_at=now() WHERE id=?", id);
    }

    @Override
    public void mailpitSent(UUID id) {
        jdbc.update("UPDATE notification SET mailpit_sent_at=now() WHERE id=?", id);
    }

    @Override
    public void mailFailed(UUID id) {
        jdbc.update(
                "UPDATE notification SET"
                    + " email_attempts=email_attempts+1,next_attempt_at=now()+interval '30 seconds'"
                    + " WHERE id=?",
                id);
    }
}
