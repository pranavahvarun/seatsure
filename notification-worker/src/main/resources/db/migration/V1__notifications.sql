-- The worker's own tables, in its own schema (it never touches booking-api's tables).

-- Dedup ledger: one row per event we have ever processed. PRIMARY KEY = duplicates are impossible.
CREATE TABLE processed_event (
    event_id      UUID         PRIMARY KEY,
    processed_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- What we "sent" (a real system would call an email/SMS provider here).
CREATE TABLE notification (
    id          BIGSERIAL    PRIMARY KEY,
    event_id    UUID         NOT NULL UNIQUE REFERENCES processed_event(event_id),
    booking_id  UUID         NOT NULL,
    user_id     VARCHAR(64)  NOT NULL,
    channel     VARCHAR(16)  NOT NULL,
    message     TEXT         NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
