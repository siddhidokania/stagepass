package com.stagepass.service;

import com.stagepass.config.DataSeeder;
import com.stagepass.model.SeatTier;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RedisKeysTest {

    @Test
    void seatLockKeyRoundTrips() {
        UUID eventId = UUID.randomUUID();
        UUID seatId = UUID.randomUUID();
        String key = RedisKeys.seatLock(eventId, seatId);

        assertThat(key).isEqualTo("seat_lock:" + eventId + ":" + seatId);
        assertThat(RedisKeys.parseSeatLock(key)).contains(new RedisKeys.SeatLockKey(eventId, seatId));
        assertThat(RedisKeys.parseSeatLock("idempotency:abc")).isEmpty();
        assertThat(RedisKeys.parseSeatLock("seat_lock:not-a-uuid:x")).isEmpty();
    }

    @Test
    void seederTierAndPricingMatchesSpec() {
        assertThat(DataSeeder.tierFor("A")).isEqualTo(SeatTier.VIP);
        assertThat(DataSeeder.tierFor("B")).isEqualTo(SeatTier.GOLD);
        assertThat(DataSeeder.tierFor("C")).isEqualTo(SeatTier.GOLD);
        assertThat(DataSeeder.tierFor("D")).isEqualTo(SeatTier.SILVER);
        assertThat(DataSeeder.tierFor("E")).isEqualTo(SeatTier.SILVER);
        assertThat(DataSeeder.priceFor("A")).isEqualByComparingTo("2500");
        assertThat(DataSeeder.priceFor("C")).isEqualByComparingTo("1500");
        assertThat(DataSeeder.priceFor("E")).isEqualByComparingTo("800");
    }

    @Test
    void bookingReferenceFormat() {
        BookingReferenceGenerator generator = new BookingReferenceGenerator(null);
        for (int i = 0; i < 200; i++) {
            assertThat(generator.randomReference()).matches("SP-[A-HJ-NP-Z2-9]{6}");
        }
    }
}
