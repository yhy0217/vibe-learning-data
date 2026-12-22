package com.faire.catalogs.pricing_parity.downrank

import com.faire.api.isIllegalArgumentException
import com.faire.catalogs.persistence.pricing_parity.downrank.entities.PricingDownrankScores
import com.faire.catalogs.persistence.pricing_parity.downrank.entities.PricingDownrankSignal
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankShadowRunBuilder
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankSyncPlan
import com.faire.common.DateTimes
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.joda.time.LocalDate
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.HexFormat

private const val EMPTY_SHA256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"

@TagProductArea(ProductArea.PRICING_PARITY)
internal class PricingDownrankShadowRunBuilderTest {
    @Test
    fun `scheduledDagCutoffTime resolves 00_00 UTC across both EST and EDT without DST drift`() {
        val estRun = DateTime(2026, 12, 14, 16, 0, DateTimes.EASTERN_TIMEZONE)
        val edtRun = DateTime(2026, 7, 14, 16, 0, DateTimes.EASTERN_TIMEZONE)

        assertThat(PricingDownrankShadowRunBuilder.scheduledDagCutoffTime(estRun, scheduledUtcHour = 0))
            .isEqualTo(DateTime.parse("2026-12-14T00:00:00.000Z"))
        assertThat(PricingDownrankShadowRunBuilder.scheduledDagCutoffTime(edtRun, scheduledUtcHour = 0))
            .isEqualTo(DateTime.parse("2026-07-14T00:00:00.000Z"))
    }

    @Test
    fun `scheduledDagCutoffTime rolls back to previous UTC day when replicaEvaluationTime is before scheduled hour`() {
        val earlyUtcRun = DateTime.parse("2026-12-14T03:30:00.000Z")

        assertThat(PricingDownrankShadowRunBuilder.scheduledDagCutoffTime(earlyUtcRun, scheduledUtcHour = 5))
            .isEqualTo(DateTime.parse("2026-12-13T05:00:00.000Z"))
    }

    @Test
    fun `scheduledDagCutoffTime rejects invalid UTC hours`() {
        val now = DateTime.parse("2026-12-14T21:00:00.000Z")

        assertThatThrownBy {
            PricingDownrankShadowRunBuilder.scheduledDagCutoffTime(now, scheduledUtcHour = -1)
        }.isIllegalArgumentException("scheduledUtcHour must be between 0 and 23: -1")
        assertThatThrownBy {
            PricingDownrankShadowRunBuilder.scheduledDagCutoffTime(now, scheduledUtcHour = 24)
        }.isIllegalArgumentException("scheduledUtcHour must be between 0 and 23: 24")
    }

    @Test
    fun `empty active set produces zero batches, empty SHA-256, and complete summary metadata`() {
        val cutoffTime = DateTime.parse("2026-12-14T00:00:00.000Z")
        val replicaEvalTime = DateTime(2026, 12, 14, 16, 0, DateTimes.EASTERN_TIMEZONE)

        val shadowRun = PricingDownrankShadowRunBuilder.build(
            runId = "run-empty",
            scheduledCutoffPlan = planAt(cutoffTime, mapOf()),
            liveReplicaPlan = planAt(replicaEvalTime, mapOf()),
        )

        assertThat(shadowRun.targetSnapshotDate).isEqualTo(LocalDate(2026, 12, 14))
        assertThat(shadowRun.scheduledDagCutoffTimeUtc).isEqualTo("2026-12-14T00:00:00.000Z")
        assertThat(shadowRun.replicaEvaluationTimeUtc).isEqualTo("2026-12-14T21:00:00.000Z")
        assertThat(shadowRun.expectedProductCount).isEqualTo(0)
        assertThat(shadowRun.batches).isEmpty()
        assertThat(shadowRun.checksumSha256).isEqualTo(EMPTY_SHA256)

        val summary = shadowRun.toSummaryLogMetadata()
        assertThat(summary).containsAllEntriesOf(
            mapOf(
                CustomLogDetails.key("schemaVersion") to 1,
                CustomLogDetails.key("runId") to "run-empty",
                CustomLogDetails.key("targetSnapshotDate") to "2026-12-14",
                CustomLogDetails.key("scheduledDagCutoffTime") to "2026-12-14T00:00:00.000Z",
                CustomLogDetails.key("replicaEvaluationTime") to "2026-12-14T21:00:00.000Z",
                CustomLogDetails.key("evaluationSource") to "CURRENT_REPLICA",
                CustomLogDetails.key("expectedProductCount") to 0,
                CustomLogDetails.key("totalBatches") to 0,
                CustomLogDetails.key("maxBatchSize") to PricingDownrankShadowRunBuilder.DEFAULT_MAX_BATCH_SIZE,
                CustomLogDetails.key("checksumAlgorithm") to "SHA-256",
                CustomLogDetails.key("checksumSha256") to EMPTY_SHA256,
                CustomLogDetails.key("liveReplicaActiveCount") to 0,
                CustomLogDetails.key("liveReplicaLiftedCount") to 0,
                CustomLogDetails.key("cutoffVsLiveAddedCount") to 0,
                CustomLogDetails.key("cutoffVsLiveDroppedCount") to 0,
            ),
        )
    }

    @Test
    fun `default batch size splits 405 products into 3 bounded batches with canonical sort and verifiable checksum`() {
        val cutoffTime = DateTime.parse("2026-12-14T00:00:00.000Z")
        val replicaEvalTime = DateTime.parse("2026-12-14T21:00:00.000Z")
        val products = (405 downTo 1).associate { index ->
            "p_%04d".format(index).toToken<PRODUCT>() to PricingDownrankScores.EGREGIOUS_MSRP_SCORE
        }

        val shadowRun = PricingDownrankShadowRunBuilder.build(
            runId = "run-405",
            scheduledCutoffPlan = planAt(cutoffTime, products),
            liveReplicaPlan = planAt(replicaEvalTime, products),
        )

        assertThat(shadowRun.expectedProductCount).isEqualTo(405)
        assertThat(shadowRun.batches).hasSize(3)
        assertThat(shadowRun.batches.map { it.batchIndex }).containsExactly(0, 1, 2)
        assertThat(shadowRun.batches.map { it.totalBatches }).containsExactly(3, 3, 3)
        assertThat(shadowRun.batches.map { it.batchSize }).containsExactly(200, 200, 5)
        assertThat(shadowRun.batches.first().entries.first()).isEqualTo("p_0001:99")
        assertThat(shadowRun.batches.last().entries.last()).isEqualTo("p_0405:99")

        val reconstructedEntries = shadowRun.batches.flatMap { batch ->
            val metadata = batch.toLogMetadata(shadowRun)
            assertThat(metadata[CustomLogDetails.key("schemaVersion")]).isEqualTo(1)
            assertThat(metadata[CustomLogDetails.key("runId")]).isEqualTo("run-405")
            assertThat(metadata[CustomLogDetails.key("targetSnapshotDate")]).isEqualTo("2026-12-14")
            assertThat(metadata[CustomLogDetails.key("scheduledDagCutoffTime")]).isEqualTo("2026-12-14T00:00:00.000Z")
            assertThat(metadata[CustomLogDetails.key("replicaEvaluationTime")]).isEqualTo("2026-12-14T21:00:00.000Z")
            assertThat(metadata[CustomLogDetails.key("batchIndex")]).isEqualTo(batch.batchIndex)
            assertThat(metadata[CustomLogDetails.key("totalBatches")]).isEqualTo(3)
            assertThat(metadata[CustomLogDetails.key("batchSize")]).isEqualTo(batch.batchSize)
            (metadata[CustomLogDetails.key("entries")] as String).split(",")
        }

        assertThat(reconstructedEntries).hasSize(405)
        assertThat(reconstructedEntries).isSorted()
        assertThat(sha256Hex(reconstructedEntries.joinToString("\n")))
            .isEqualTo(shadowRun.toSummaryLogMetadata()[CustomLogDetails.key("checksumSha256")])
    }

    @Test
    fun `exact batch boundary produces single batch and tracks cutoff versus live replica differences`() {
        val cutoffTime = DateTime.parse("2026-12-14T00:00:00.000Z")
        val replicaEvalTime = DateTime.parse("2026-12-14T21:00:00.000Z")
        val tokenA = "p_a".toToken<PRODUCT>()
        val tokenB = "p_b".toToken<PRODUCT>()
        val tokenC = "p_c".toToken<PRODUCT>()
        val liftedToken = "p_lifted".toToken<PRODUCT>()

        val shadowRun = PricingDownrankShadowRunBuilder.build(
            runId = "run-boundary",
            scheduledCutoffPlan = planAt(cutoffTime, mapOf(tokenB to 99L, tokenA to 99L)),
            liveReplicaPlan = planAt(
                evaluatedAt = replicaEvalTime,
                activeScores = mapOf(tokenB to 99L, tokenC to 99L),
                liftedProductTokens = setOf(liftedToken),
            ),
            maxBatchSize = 2,
        )

        assertThat(shadowRun.batches).hasSize(1)
        assertThat(shadowRun.batches.single().encodedEntries).isEqualTo("p_a:99,p_b:99")
        assertThat(shadowRun.checksumSha256).isEqualTo(sha256Hex("p_a:99\np_b:99"))
        assertThat(shadowRun.liveReplicaActiveCount).isEqualTo(2)
        assertThat(shadowRun.liveReplicaLiftedCount).isEqualTo(1)
        assertThat(shadowRun.cutoffVsLiveAddedCount).isEqualTo(1)
        assertThat(shadowRun.cutoffVsLiveDroppedCount).isEqualTo(1)
    }

    private fun planAt(
        evaluatedAt: DateTime,
        activeScores: Map<Token<PRODUCT>, Long>,
        liftedProductTokens: Set<Token<PRODUCT>> = setOf(),
    ): PricingDownrankSyncPlan = PricingDownrankSyncPlan(
        evaluatedAt = evaluatedAt.withZone(DateTimeZone.UTC),
        brandTokens = null,
        evaluatedSignals = setOf(PricingDownrankSignal.EGREGIOUS_MSRP),
        activeScoresByProductToken = activeScores,
        liftedProductTokens = liftedProductTokens,
        addedProductTokens = activeScores.keys,
        previousActiveProductCount = 0,
        activeProductCountBySignal = mapOf(PricingDownrankSignal.EGREGIOUS_MSRP to activeScores.size),
        upserts = listOf(),
        drops = listOf(),
    )

    private fun sha256Hex(payload: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(payload.toByteArray(StandardCharsets.UTF_8))
        return HexFormat.of().formatHex(digest)
    }
}
