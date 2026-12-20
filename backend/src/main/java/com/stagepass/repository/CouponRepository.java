package com.stagepass.repository;

import com.stagepass.model.Coupon;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CouponRepository extends JpaRepository<Coupon, UUID> {

    Optional<Coupon> findByCode(String code);

    @Query("select c from Coupon c where c.active = true and c.validFrom <= :now and c.validUntil > :now "
            + "and (c.usageLimit is null or c.usedCount < c.usageLimit) order by c.code")
    List<Coupon> findAvailable(@Param("now") Instant now);

    /**
     * Uses up one redemption, atomically.
     * <p>
     * This is the coupon version of the seat-locking problem: if 1,000 people press Pay at once on a code limited to
     * 100 uses, a "read used_count, check it, then write used_count + 1" approach lets many of them read 99 and all
     * succeed. Here the check and the increment are one UPDATE statement. PostgreSQL locks the row while it updates
     * it, so concurrent requests queue up, each re-checks {@code used_count < usage_limit} against the latest value,
     * and once the limit is reached the UPDATE matches 0 rows.
     *
     * @return 1 if a use was granted, 0 if the coupon is used up, expired or inactive
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            UPDATE coupons SET used_count = used_count + 1
            WHERE id = :id AND active AND valid_from <= :now AND valid_until > :now
              AND (usage_limit IS NULL OR used_count < usage_limit)
            """, nativeQuery = true)
    int redeem(@Param("id") UUID id, @Param("now") Instant now);

    /** Gives a use back when a booking that used this code is cancelled. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE coupons SET used_count = GREATEST(used_count - 1, 0) WHERE code = :code", nativeQuery = true)
    int release(@Param("code") String code);
}
