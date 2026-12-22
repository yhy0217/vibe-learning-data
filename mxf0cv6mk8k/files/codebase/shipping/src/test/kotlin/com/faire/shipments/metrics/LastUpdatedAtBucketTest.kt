package com.faire.shipments.metrics

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock.Companion.FAIRE_EPOCH
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class LastUpdatedAtBucketTest {

    @Test
    fun `null lastUpdatedAt maps to NULL`() {
        assertThat(LastUpdatedAtBucket.from(lastUpdatedAt = null, now = FAIRE_EPOCH))
            .isEqualTo(LastUpdatedAtBucket.NULL)
    }

    @Test
    fun `future lastUpdatedAt (clock skew) maps to LT_4_HOURS`() {
        assertThat(LastUpdatedAtBucket.from(lastUpdatedAt = FAIRE_EPOCH.plusHours(1), now = FAIRE_EPOCH))
            .isEqualTo(LastUpdatedAtBucket.LT_4_HOURS)
    }

    @Test
    fun `lastUpdatedAt just under 4 hours old maps to LT_4_HOURS`() {
        assertThat(
            LastUpdatedAtBucket.from(
                lastUpdatedAt = FAIRE_EPOCH.minusHours(3),
                now = FAIRE_EPOCH,
            ),
        ).isEqualTo(LastUpdatedAtBucket.LT_4_HOURS)
    }

    @Test
    fun `lastUpdatedAt exactly 4 hours old maps to LT_8_HOURS`() {
        assertThat(LastUpdatedAtBucket.from(lastUpdatedAt = FAIRE_EPOCH.minusHours(4), now = FAIRE_EPOCH))
            .isEqualTo(LastUpdatedAtBucket.LT_8_HOURS)
    }

    @Test
    fun `lastUpdatedAt just under 8 hours old maps to LT_8_HOURS`() {
        assertThat(
            LastUpdatedAtBucket.from(
                lastUpdatedAt = FAIRE_EPOCH.minusHours(7),
                now = FAIRE_EPOCH,
            ),
        ).isEqualTo(LastUpdatedAtBucket.LT_8_HOURS)
    }

    @Test
    fun `lastUpdatedAt exactly 8 hours old maps to LT_12_HOURS`() {
        assertThat(LastUpdatedAtBucket.from(lastUpdatedAt = FAIRE_EPOCH.minusHours(8), now = FAIRE_EPOCH))
            .isEqualTo(LastUpdatedAtBucket.LT_12_HOURS)
    }

    @Test
    fun `lastUpdatedAt just under 12 hours old maps to LT_12_HOURS`() {
        assertThat(
            LastUpdatedAtBucket.from(
                lastUpdatedAt = FAIRE_EPOCH.minusHours(11),
                now = FAIRE_EPOCH,
            ),
        ).isEqualTo(LastUpdatedAtBucket.LT_12_HOURS)
    }

    @Test
    fun `lastUpdatedAt exactly 12 hours old maps to LT_16_HOURS`() {
        assertThat(
            LastUpdatedAtBucket.from(
                lastUpdatedAt = FAIRE_EPOCH.minusHours(12),
                now = FAIRE_EPOCH,
            ),
        ).isEqualTo(LastUpdatedAtBucket.LT_16_HOURS)
    }

    @Test
    fun `lastUpdatedAt just under 16 hours old maps to LT_16_HOURS`() {
        assertThat(
            LastUpdatedAtBucket.from(
                lastUpdatedAt = FAIRE_EPOCH.minusHours(15),
                now = FAIRE_EPOCH,
            ),
        ).isEqualTo(LastUpdatedAtBucket.LT_16_HOURS)
    }

    @Test
    fun `lastUpdatedAt exactly 16 hours old maps to LT_20_HOURS`() {
        assertThat(
            LastUpdatedAtBucket.from(
                lastUpdatedAt = FAIRE_EPOCH.minusHours(16),
                now = FAIRE_EPOCH,
            ),
        ).isEqualTo(LastUpdatedAtBucket.LT_20_HOURS)
    }

    @Test
    fun `lastUpdatedAt just under 20 hours old maps to LT_20_HOURS`() {
        assertThat(
            LastUpdatedAtBucket.from(
                lastUpdatedAt = FAIRE_EPOCH.minusHours(19),
                now = FAIRE_EPOCH,
            ),
        ).isEqualTo(LastUpdatedAtBucket.LT_20_HOURS)
    }

    @Test
    fun `lastUpdatedAt exactly 20 hours old maps to LT_1_DAY`() {
        assertThat(
            LastUpdatedAtBucket.from(
                lastUpdatedAt = FAIRE_EPOCH.minusHours(20),
                now = FAIRE_EPOCH,
            ),
        ).isEqualTo(LastUpdatedAtBucket.LT_1_DAY)
    }

    @Test
    fun `lastUpdatedAt just under 1 day old maps to LT_1_DAY`() {
        assertThat(LastUpdatedAtBucket.from(lastUpdatedAt = FAIRE_EPOCH.minusHours(23), now = FAIRE_EPOCH))
            .isEqualTo(LastUpdatedAtBucket.LT_1_DAY)
    }

    @Test
    fun `lastUpdatedAt exactly 1 day old maps to LT_2_DAYS`() {
        assertThat(LastUpdatedAtBucket.from(lastUpdatedAt = FAIRE_EPOCH.minusDays(1), now = FAIRE_EPOCH))
            .isEqualTo(LastUpdatedAtBucket.LT_2_DAYS)
    }

    @Test
    fun `lastUpdatedAt just under 2 days old maps to LT_2_DAYS`() {
        assertThat(
            LastUpdatedAtBucket.from(
                lastUpdatedAt = FAIRE_EPOCH.minusDays(1).minusHours(23),
                now = FAIRE_EPOCH,
            ),
        )
            .isEqualTo(LastUpdatedAtBucket.LT_2_DAYS)
    }

    @Test
    fun `lastUpdatedAt exactly 2 days old maps to LT_7_DAYS`() {
        assertThat(LastUpdatedAtBucket.from(lastUpdatedAt = FAIRE_EPOCH.minusDays(2), now = FAIRE_EPOCH))
            .isEqualTo(LastUpdatedAtBucket.LT_7_DAYS)
    }

    @Test
    fun `lastUpdatedAt just under 7 days old maps to LT_7_DAYS`() {
        assertThat(
            LastUpdatedAtBucket.from(
                lastUpdatedAt = FAIRE_EPOCH.minusDays(6).minusHours(23),
                now = FAIRE_EPOCH,
            ),
        )
            .isEqualTo(LastUpdatedAtBucket.LT_7_DAYS)
    }

    @Test
    fun `lastUpdatedAt exactly 7 days old maps to LT_30_DAYS`() {
        assertThat(LastUpdatedAtBucket.from(lastUpdatedAt = FAIRE_EPOCH.minusDays(7), now = FAIRE_EPOCH))
            .isEqualTo(LastUpdatedAtBucket.LT_30_DAYS)
    }

    @Test
    fun `lastUpdatedAt just under 30 days old maps to LT_30_DAYS`() {
        assertThat(
            LastUpdatedAtBucket.from(
                lastUpdatedAt = FAIRE_EPOCH.minusDays(29).minusHours(23),
                now = FAIRE_EPOCH,
            ),
        )
            .isEqualTo(LastUpdatedAtBucket.LT_30_DAYS)
    }

    @Test
    fun `lastUpdatedAt exactly 30 days old maps to GTE_30_DAYS`() {
        assertThat(LastUpdatedAtBucket.from(lastUpdatedAt = FAIRE_EPOCH.minusDays(30), now = FAIRE_EPOCH))
            .isEqualTo(LastUpdatedAtBucket.GTE_30_DAYS)
    }

    @Test
    fun `lastUpdatedAt very old maps to GTE_30_DAYS`() {
        assertThat(LastUpdatedAtBucket.from(lastUpdatedAt = FAIRE_EPOCH.minusYears(1), now = FAIRE_EPOCH))
            .isEqualTo(LastUpdatedAtBucket.GTE_30_DAYS)
    }
}
