package com.faire.catalogs.post_transaction_work.kafka_pilot

import com.faire.core.event.KafkaCluster
import com.faire.core.event.KafkaClusterResolver
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.google.gson.Gson
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.time.Instant

@TagProductArea(ProductArea.COCKROACH_DB)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
internal class PtwKafkaShadowTest {
    private val gson = Gson()
    private val baseTime = Instant.ofEpochSecond(1_700_000_000L)

    @Test
    fun `both shadow routes target Core Kafka`() {
        assertThat(KafkaClusterResolver.resolve(PtwShadowAlphaEvent::class.java)).isEqualTo(KafkaCluster.CORE)
        assertThat(KafkaClusterResolver.resolve(PtwShadowBetaEvent::class.java)).isEqualTo(KafkaCluster.CORE)
    }

    @Test
    fun `decodes a row and measures age from the physical HLC`() {
        val raw = """{"probe_id":"probe-a","__crdb__":{"updated":"1700000000000123456.0000000004"}}"""
        assertThat(sample(raw, baseTime.plusMillis(9))).isEqualTo(PtwShadowEvent.Sample(RecordKind.ROW, 9L))
    }

    @Test
    fun `measures a resolved frontier separately from a row`() {
        val raw = """{"__crdb__":{"resolved":"1700000000000000000.0000000000"}}"""
        assertThat(sample(raw, baseTime.plusMillis(21), PtwShadowBetaEvent::class.java))
            .isEqualTo(PtwShadowEvent.Sample(RecordKind.RESOLVED, 21L))
    }

    @Test
    fun `marks an unparseable HLC as invalid`() {
        val invalid = """{"probe_id":"a","__crdb__":{"updated":"not-a-timestamp"}}"""

        assertThat(sample(invalid)).isEqualTo(PtwShadowEvent.Sample(RecordKind.INVALID))
    }

    @Test
    fun `marks a future HLC as clock skew`() {
        val future = """{"probe_id":"b","__crdb__":{"updated":"1700000000002000000.0000000000"}}"""

        assertThat(sample(future))
            .isEqualTo(PtwShadowEvent.Sample(RecordKind.CLOCK_SKEW))
    }

    @ParameterizedTest
    @MethodSource("invalidRecords")
    fun `rejects invalid CDC record shapes or non-positive timestamps`(raw: String) {
        assertThat(sample(raw)).isEqualTo(PtwShadowEvent.Sample(RecordKind.INVALID))
    }

    fun invalidRecords(): List<String> = listOf(
        """{"probe_id":"a"}""",
        """{"probe_id":"   ","__crdb__":{"updated":"1700000000000000000.0000000000"}}""",
        """{"__crdb__":{"updated":"1700000000000000000.0000000000"}}""",
        """{"probe_id":"a","__crdb__":{"resolved":"1700000000000000000.0000000000"}}""",
        """{"probe_id":"a","__crdb__":{"updated":"1700000000000000000","resolved":"1700000000000000000"}}""",
        """{"__crdb__":{"updated":"1700000000000000000","resolved":"1700000000000000000"}}""",
        """{"probe_id":"a","__crdb__":{"updated":"0.0000000000"}}""",
        """{"__crdb__":{"resolved":"-1.0000000000"}}""",
    )

    private fun sample(
        raw: String,
        now: Instant = baseTime,
        type: Class<out PtwShadowEvent> = PtwShadowAlphaEvent::class.java,
    ): PtwShadowEvent.Sample = gson.fromJson(raw, type).sample(now)
}
