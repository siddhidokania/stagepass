-- User accounts, and bookings owned by a user.
CREATE TABLE users (
    id            UUID PRIMARY KEY,
    email         VARCHAR(255) NOT NULL,
    full_name     VARCHAR(120) NOT NULL,
    phone         VARCHAR(20),
    password_hash VARCHAR(100) NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- Emails are stored lower-cased; the expression index also guards against mixed-case duplicates.
CREATE UNIQUE INDEX uq_users_email ON users (lower(email));

-- Bookings made before accounts existed keep user_id = NULL.
ALTER TABLE bookings ADD COLUMN user_id UUID REFERENCES users (id);
ALTER TABLE bookings ADD COLUMN cancelled_at TIMESTAMPTZ;

CREATE INDEX idx_bookings_user_created ON bookings (user_id, created_at DESC);
