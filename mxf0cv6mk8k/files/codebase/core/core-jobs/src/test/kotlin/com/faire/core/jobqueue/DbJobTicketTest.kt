package com.faire.core.jobqueue

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.JOBS)
internal class DbJobTicketTest {
    @Test
    fun `generateId creates unique IDs for same timestamp`() {
        val timestamp = DateTime.parse("2025-12-04T14:00:00Z")
        val ids = (1..100).map { DbJobTicket.generateId(timestamp) }

        assertThat(ids).hasSize(100)
        assertThat(ids.toSet()).hasSize(100)
    }

    @Test
    fun `generateId encodes timestamp in high bits`() {
        val timestamp = DateTime.parse("2025-12-04T14:00:00Z")
        val expectedTimestampSeconds = timestamp.millis / 1000

        val ids = (1..100).map { DbJobTicket.generateId(timestamp) }

        for (id in ids) {
            val extractedTimestamp = DbJobTicket.extractTimestampSeconds(id)
            assertThat(extractedTimestamp).isEqualTo(expectedTimestampSeconds)
        }
    }

    @Test
    fun `generateId maintains time ordering`() {
        val baseTime = DateTime.parse("2025-12-04T14:00:00Z")
        val time1 = baseTime
        val time2 = baseTime.plusSeconds(1)
        val time3 = baseTime.plusSeconds(2)

        val id1 = DbJobTicket.generateId(time1)
        val id2 = DbJobTicket.generateId(time2)
        val id3 = DbJobTicket.generateId(time3)

        assertThat(id1).isLessThan(id2)
        assertThat(id2).isLessThan(id3)
    }

    @Test
    fun `dateTimeToMinId returns minimum ID for timestamp`() {
        val timestamp = DateTime.parse("2025-12-04T14:00:00Z")
        val minId = DbJobTicket.dateTimeToMinId(timestamp)

        // Generate 100 IDs for the same timestamp
        val ids = (1..100).map { DbJobTicket.generateId(timestamp) }

        // All generated IDs should be greater than or equal to the minimum ID
        for (id in ids) {
            assertThat(id).isGreaterThanOrEqualTo(minId)
        }

        // The minimum ID should have all random bits set to 0
        val randomBitsMask = (1L shl 30) - 1
        assertThat(minId and randomBitsMask).isEqualTo(0)
    }

    @Test
    fun `extractTimestampSeconds is inverse of dateTimeToMinId timestamp portion`() {
        val timestamp = DateTime.parse("2025-12-04T14:00:00Z")
        val expectedSeconds = timestamp.millis / 1000

        val minId = DbJobTicket.dateTimeToMinId(timestamp)
        val extractedSeconds = DbJobTicket.extractTimestampSeconds(minId)

        assertThat(extractedSeconds).isEqualTo(expectedSeconds)
    }
}
