package com.faire.catalogs.post_transaction_work

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.COCKROACH_DB)
internal class PostTransactionWorkPollScheduleTest {
    @Test
    fun `sleeps the full interval when the cycle took no time`() {
        assertThat(
            PostTransactionWorkPollSchedule.remainingSleepMillis(pollIntervalMillis = 5_000, cycleElapsedMillis = 0),
        ).isEqualTo(5_000)
    }

    @Test
    fun `sleeps only the remainder when the cycle used part of the interval`() {
        assertThat(
            PostTransactionWorkPollSchedule.remainingSleepMillis(pollIntervalMillis = 5_000, cycleElapsedMillis = 2_000),
        ).isEqualTo(3_000)
    }

    @Test
    fun `does not sleep when the cycle filled the interval exactly`() {
        assertThat(
            PostTransactionWorkPollSchedule.remainingSleepMillis(pollIntervalMillis = 5_000, cycleElapsedMillis = 5_000),
        ).isEqualTo(0)
    }

    @Test
    fun `does not sleep when the cycle overran the interval`() {
        assertThat(
            PostTransactionWorkPollSchedule.remainingSleepMillis(pollIntervalMillis = 5_000, cycleElapsedMillis = 9_000),
        ).isEqualTo(0)
    }
}
