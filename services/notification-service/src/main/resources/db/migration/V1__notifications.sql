CREATE TABLE user_contact(user_id BIGINT PRIMARY KEY,email VARCHAR(254),changed_at TIMESTAMPTZ NOT NULL);
CREATE TABLE notification(id UUID PRIMARY KEY,recipient_id BIGINT NOT NULL,type VARCHAR(100) NOT NULL,
 message TEXT NOT NULL,created_at TIMESTAMPTZ NOT NULL,read_at TIMESTAMPTZ,email_sent_at TIMESTAMPTZ,
 email_attempts INT NOT NULL DEFAULT 0,next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now());
CREATE INDEX notification_recipient ON notification(recipient_id,created_at DESC);
CREATE TABLE processed_event(id UUID PRIMARY KEY);
