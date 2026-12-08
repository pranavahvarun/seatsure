-- SeatSure schema. Seat states: AVAILABLE -> HELD -> BOOKED (HELD -> AVAILABLE on expiry/cancel)

CREATE TABLE event (
    id          BIGSERIAL    PRIMARY KEY,
    name        VARCHAR(200) NOT NULL,
    venue       VARCHAR(200) NOT NULL,
    starts_at   TIMESTAMPTZ  NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- A hold reserves seats for a few minutes while the user pays
CREATE TABLE hold (
    id          UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    event_id    BIGINT       NOT NULL REFERENCES event(id),
    user_id     VARCHAR(64)  NOT NULL,
    status      VARCHAR(16)  NOT NULL CHECK (status IN ('ACTIVE','CONFIRMED','EXPIRED','CANCELLED')),
    expires_at  TIMESTAMPTZ  NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
-- the expiry job looks for ACTIVE holds past expires_at
CREATE INDEX idx_hold_active_expiry ON hold (expires_at) WHERE status = 'ACTIVE';

CREATE TABLE seat (
    id          BIGSERIAL     PRIMARY KEY,
    event_id    BIGINT        NOT NULL REFERENCES event(id),
    row_label   VARCHAR(4)    NOT NULL,
    seat_number INT           NOT NULL,
    price       NUMERIC(10,2) NOT NULL,
    status      VARCHAR(16)   NOT NULL DEFAULT 'AVAILABLE' CHECK (status IN ('AVAILABLE','HELD','BOOKED')),
    hold_id     UUID          REFERENCES hold(id),
    version     BIGINT        NOT NULL DEFAULT 0,      -- used by the optimistic-locking experiment
    UNIQUE (event_id, row_label, seat_number)
);
CREATE INDEX idx_seat_event ON seat (event_id);
CREATE INDEX idx_seat_hold  ON seat (hold_id);

CREATE TABLE booking (
    id               UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    hold_id          UUID          NOT NULL UNIQUE REFERENCES hold(id),   -- one booking per hold
    event_id         BIGINT        NOT NULL REFERENCES event(id),
    user_id          VARCHAR(64)   NOT NULL,
    amount           NUMERIC(10,2) NOT NULL,
    status           VARCHAR(16)   NOT NULL CHECK (status IN ('CONFIRMED','FAILED')),
    idempotency_key  VARCHAR(100)  NOT NULL UNIQUE,                        -- retry-safe confirm
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now()
);

-- Outbox: events written in the same transaction as the booking, published to Kafka later (Week 2)
CREATE TABLE outbox (
    id            UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    aggregate_id  VARCHAR(64)  NOT NULL,
    type          VARCHAR(64)  NOT NULL,
    payload       JSONB        NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    published_at  TIMESTAMPTZ
);
CREATE INDEX idx_outbox_unpublished ON outbox (created_at) WHERE published_at IS NULL;
