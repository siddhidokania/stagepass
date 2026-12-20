-- ---------------------------------------------------------------------------------------------------------------
-- 1. Discovery: every event belongs to a city and a category, so the home page can filter by them.
-- ---------------------------------------------------------------------------------------------------------------
ALTER TABLE events ADD COLUMN city VARCHAR(60);
ALTER TABLE events ADD COLUMN category VARCHAR(20);

-- Back-fill events that already exist (the three original seed events) before making the columns required.
UPDATE events SET city = CASE
        WHEN venue ILIKE '%Delhi%' THEN 'Delhi'
        WHEN venue ILIKE '%Mumbai%' THEN 'Mumbai'
        WHEN venue ILIKE '%Bengaluru%' OR venue ILIKE '%Bangalore%' THEN 'Bengaluru'
        WHEN venue ILIKE '%Hyderabad%' THEN 'Hyderabad'
        WHEN venue ILIKE '%Pune%' THEN 'Pune'
        WHEN venue ILIKE '%Kolkata%' THEN 'Kolkata'
        ELSE 'Delhi'
    END;
UPDATE events SET category = CASE
        WHEN title ILIKE '%comedy%' OR title ILIKE '%stand-up%' THEN 'COMEDY'
        WHEN title ILIKE '%esports%' OR title ILIKE '%championship%' THEN 'SPORTS'
        ELSE 'MUSIC'
    END;

ALTER TABLE events ALTER COLUMN city SET NOT NULL;
ALTER TABLE events ALTER COLUMN category SET NOT NULL;
ALTER TABLE events ADD CONSTRAINT ck_events_category
    CHECK (category IN ('MUSIC', 'COMEDY', 'THEATRE', 'SPORTS', 'WORKSHOP'));

-- The home page almost always asks "events in <city>, soonest first", so index exactly that.
CREATE INDEX idx_events_city_date ON events (city, event_date);
CREATE INDEX idx_events_category_date ON events (category, event_date);
-- Used by the "under ₹X" price filter (does this event have any seat at or below X?).
CREATE INDEX idx_seats_event_price ON seats (event_id, price);

-- ---------------------------------------------------------------------------------------------------------------
-- 2. Offers and coupon codes.
-- ---------------------------------------------------------------------------------------------------------------
CREATE TABLE coupons (
    id                  UUID PRIMARY KEY,
    code                VARCHAR(30)    NOT NULL,
    description         VARCHAR(255)   NOT NULL,
    discount_type       VARCHAR(10)    NOT NULL CHECK (discount_type IN ('PERCENT', 'FLAT')),
    discount_value      DECIMAL(10, 2) NOT NULL CHECK (discount_value > 0),
    max_discount        DECIMAL(10, 2) CHECK (max_discount IS NULL OR max_discount > 0),
    min_order_amount    DECIMAL(10, 2) NOT NULL DEFAULT 0 CHECK (min_order_amount >= 0),
    usage_limit         INT            CHECK (usage_limit IS NULL OR usage_limit > 0),
    used_count          INT            NOT NULL DEFAULT 0 CHECK (used_count >= 0),
    first_booking_only  BOOLEAN        NOT NULL DEFAULT false,
    valid_from          TIMESTAMPTZ    NOT NULL,
    valid_until         TIMESTAMPTZ    NOT NULL,
    active              BOOLEAN        NOT NULL DEFAULT true,
    created_at          TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CONSTRAINT uq_coupons_code UNIQUE (code),
    CONSTRAINT ck_coupons_percent CHECK (discount_type <> 'PERCENT' OR discount_value <= 100),
    CONSTRAINT ck_coupons_window CHECK (valid_until > valid_from),
    -- Last line of defence: the database itself refuses to hand out more uses than the limit.
    CONSTRAINT ck_coupons_usage CHECK (usage_limit IS NULL OR used_count <= usage_limit)
);

ALTER TABLE bookings ADD COLUMN subtotal_amount DECIMAL(10, 2);
ALTER TABLE bookings ADD COLUMN discount_amount DECIMAL(10, 2) NOT NULL DEFAULT 0;
ALTER TABLE bookings ADD COLUMN coupon_code VARCHAR(30);
UPDATE bookings SET subtotal_amount = total_amount;
ALTER TABLE bookings ALTER COLUMN subtotal_amount SET NOT NULL;

-- Each account can use a given code on only one active (confirmed) booking. Cancelling frees the code again.
CREATE UNIQUE INDEX uq_bookings_user_coupon ON bookings (user_id, coupon_code)
    WHERE coupon_code IS NOT NULL AND status = 'CONFIRMED';

INSERT INTO coupons (id, code, description, discount_type, discount_value, max_discount, min_order_amount,
                     usage_limit, first_booking_only, valid_from, valid_until)
VALUES
    (gen_random_uuid(), 'FIRST50', '50% off your first booking, up to ₹500', 'PERCENT', 50, 500, 0,
     NULL, true, now() - interval '1 day', now() + interval '1 year'),
    (gen_random_uuid(), 'STAGE200', 'Flat ₹200 off on orders above ₹1,500', 'FLAT', 200, NULL, 1500,
     NULL, false, now() - interval '1 day', now() + interval '1 year'),
    (gen_random_uuid(), 'VIP10', '10% off up to ₹1,000 on orders above ₹5,000', 'PERCENT', 10, 1000, 5000,
     NULL, false, now() - interval '1 day', now() + interval '1 year'),
    (gen_random_uuid(), 'EARLYBIRD', '15% off up to ₹750, only for the first 100 bookings', 'PERCENT', 15, 750, 0,
     100, false, now() - interval '1 day', now() + interval '1 year');

-- ---------------------------------------------------------------------------------------------------------------
-- 3. Wishlist ("Interested"): a plain many-to-many link between users and events.
-- ---------------------------------------------------------------------------------------------------------------
CREATE TABLE wishlist_items (
    user_id    UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    event_id   UUID        NOT NULL REFERENCES events (id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- The composite primary key means the same user can't save the same event twice.
    PRIMARY KEY (user_id, event_id)
);

-- The primary key already serves "my saved events"; this one serves "how many people are interested in X".
CREATE INDEX idx_wishlist_event ON wishlist_items (event_id);
