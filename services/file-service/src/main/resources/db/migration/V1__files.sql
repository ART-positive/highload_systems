CREATE TABLE event_outbox (
 id UUID PRIMARY KEY, topic VARCHAR(100) NOT NULL, payload TEXT NOT NULL,
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(), published_at TIMESTAMPTZ
);
CREATE INDEX outbox_pending ON event_outbox(created_at) WHERE published_at IS NULL;
CREATE TABLE stored_file(id UUID PRIMARY KEY, owner_id BIGINT NOT NULL, filename VARCHAR(255) NOT NULL,
 content_type VARCHAR(100) NOT NULL, content BYTEA NOT NULL CHECK(octet_length(content)<=5242880), created_at TIMESTAMPTZ NOT NULL);
CREATE INDEX stored_file_owner ON stored_file(owner_id,created_at DESC);
