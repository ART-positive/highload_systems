CREATE TABLE event_outbox (
 id UUID PRIMARY KEY, topic VARCHAR(100) NOT NULL, payload TEXT NOT NULL,
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(), published_at TIMESTAMPTZ
);
CREATE INDEX outbox_pending ON event_outbox(created_at) WHERE published_at IS NULL;
