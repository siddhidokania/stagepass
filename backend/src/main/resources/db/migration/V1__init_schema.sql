-- StagePass core schema
CREATE TYPE seat_tier AS ENUM ('VIP', 'GOLD', 'SILVER');
CREATE TYPE seat_status AS ENUM ('AVAILABLE', 'BOOKED');
CREATE TYPE booking_status AS ENUM ('CONFIRMED', 'CANCELLED');

CREATE TABLE events (
    id              UUID PRIMARY KEY,
    title           VARCHAR(255) NOT NULL,
    venue           VARCHAR(255) NOT NULL,
    event_date      TIMESTAMPTZ  NOT NULL,
    description     TEXT,
    banner_gradient VARCHAR(255),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE seats (
    id          UUID PRIMARY KEY,
    event_id    UUID          NOT NULL REFERENCES events (id) ON DELETE CASCADE,
    row_label   VARCHAR(5)    NOT NULL,
    seat_number INT           NOT NULL,
    tier        seat_tier     NOT NULL,
    price       DECIMAL(10, 2) NOT NULL CHECK (price >= 0),
    status      seat_status   NOT NULL DEFAULT 'AVAILABLE',
    version     INT           NOT NULL DEFAULT 0,
    CONSTRAINT uq_seat_position UNIQUE (event_id, row_label, seat_number)
);

CREATE INDEX idx_seats_event_id ON seats (event_id);
CREATE INDEX idx_seats_event_status ON seats (event_id, status);

CREATE TABLE bookings (
    id                UUID PRIMARY KEY,
    booking_reference VARCHAR(16)    NOT NULL,
    event_id          UUID           NOT NULL REFERENCES events (id),
    user_email        VARCHAR(255)   NOT NULL,
    user_name         VARCHAR(255)   NOT NULL,
    seat_ids          JSONB          NOT NULL,
    total_amount      DECIMAL(10, 2) NOT NULL,
    status            booking_status NOT NULL DEFAULT 'CONFIRMED',
    idempotency_key   VARCHAR(100)   NOT NULL,
    created_at        TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CONSTRAINT uq_booking_reference UNIQUE (booking_reference),
    CONSTRAINT uq_booking_idempotency_key UNIQUE (idempotency_key)
);

-- uq_booking_idempotency_key is backed by a unique B-tree index, so idempotency lookups are indexed.
CREATE INDEX idx_bookings_event_id ON bookings (event_id);
