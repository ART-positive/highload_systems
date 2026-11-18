CREATE TABLE event_outbox (
 id UUID PRIMARY KEY, topic VARCHAR(100) NOT NULL, payload TEXT NOT NULL,
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(), published_at TIMESTAMPTZ
);
CREATE INDEX outbox_pending ON event_outbox(created_at) WHERE published_at IS NULL;

INSERT INTO event_outbox(id,topic,payload)
SELECT event_id,'user-events',jsonb_build_object('eventId',event_id,'version',1,'type','USER_CHANGED',
 'recipientId',id,'email',email,'message','Контакт пользователя обновлён','occurredAt',now())::text
FROM (SELECT gen_random_uuid() event_id,id,email FROM app_user) users;
