package com.faire.catalogs.pricing_parity.downrank.service

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.CustomLogDetails
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.joda.time.LocalDate
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.HexFormat

internal data class PricingDownrankShadowBatch(
    val batchIndex: Int,
    val totalBatches: Int,
    val entries: List<String>,
) {
    val batchSize: Int
        get() = entries.size

    val encodedEntries: String
        get() = entries.joinToString(",")

    fun toLogMetadata(run: PricingDownrankShadowRun): Map<String, Any> = CustomLogDetails.metadata(
        "schemaVersion" to PricingDownrankShadowRunBuilder.SCHEMA_VERSION,
        "runId" to run.runId,
        "targetSnapshotDate" to run.targetSnapshotDate.toString(),
        "scheduledDagCutoffTime" to run.scheduledDagCutoffTimeUtc,
        "replicaEvaluationTime" to run.replicaEvaluationTimeUtc,
        "batchIndex" to batchIndex,
        "totalBatches" to totalBatches,
        "batchSize" to batchSize,
        "entries" to encodedEntries,
    )
}

internal data class PricingDownrankShadowRun(
    val runId: String,
    val targetSnapshotDate: LocalDate,
    val scheduledDagCutoffTime: DateTime,
    val replicaEvaluationTime: DateTime,
    val expectedProductCount: Int,
    val maxBatchSize: Int,
    val batches: List<PricingDownrankShadowBatch>,
    val checksumSha256: String,
    val liveReplicaActiveCount: Int,
    val liveReplicaLiftedCount: Int,
    val cutoffVsLiveAddedCount: Int,
    val cutoffVsLiveDroppedCount: Int,
) {
    val scheduledDagCutoffTimeUtc: String
        get() = scheduledDagCutoffTime.withZone(DateTimeZone.UTC).toString()

    val replicaEvaluationTimeUtc: String
        get() = replicaEvaluationTime.withZone(DateTimeZone.UTC).toString()

    fun toSummaryLogMetadata(): Map<String, Any> = CustomLogDetails.metadata(
        "schemaVersion" to PricingDownrankShadowRunBuilder.SCHEMA_VERSION,
        "runId" to runId,
        "targetSnapshotDate" to targetSnapshotDate.toString(),
        "scheduledDagCutoffTime" to scheduledDagCutoffTimeUtc,
        "replicaEvaluationTime" to replicaEvaluationTimeUtc,
        "evaluationSource" to PricingDownrankShadowRunBuilder.EVALUATION_SOURCE,
        "expectedProductCount" to expectedProductCount,
        "totalBatches" to batches.size,
        "maxBatchSize" to maxBatchSize,
        "checksumAlgorithm" to PricingDownrankShadowRunBuilder.CHECKSUM_ALGORITHM,
        "checksumSha256" to checksumSha256,
        "liveReplicaActiveCount" to liveReplicaActiveCount,
        "liveReplicaLiftedCount" to liveReplicaLiftedCount,
        "cutoffVsLiveAddedCount" to cutoffVsLiveAddedCount,
        "cutoffVsLiveDroppedCount" to cutoffVsLiveDroppedCount,
    )
}

/**
 * Builds deterministic, bounded, SHA-256-verifiable SHADOW batch and summary payloads for offline
 * Snowflake comparison against `ANALYTICS.etl_datascience.pricing_downrank_products_snapshot`.
 *
 * [scheduledDagCutoffTime] is the scheduled `@daily` DAG UTC trigger hour used for deadline checks
 * against current read-replica rows read at [PricingDownrankShadowRun.replicaEvaluationTime]; it is
 * neither the DAG's actual Snowflake SQL `current_timestamp()` execution time nor a historical
 * point-in-time replica snapshot.
 */
internal object PricingDownrankShadowRunBuilder {
    const val SCHEMA_VERSION = 1
    const val DEFAULT_MAX_BATCH_SIZE = 200
    const val BATCH_LOG_MESSAGE = "pricing_downrank_shadow_batch"
    const val SUMMARY_LOG_MESSAGE = "pricing_downrank_shadow_summary"
    const val CHECKSUM_ALGORITHM = "SHA-256"
    const val EVALUATION_SOURCE = "CURRENT_REPLICA"

    private const val MAX_UTC_HOUR = 23

    fun scheduledDagCutoffTime(
        replicaEvaluationTime: DateTime,
        scheduledUtcHour: Int,
    ): DateTime {
        require(scheduledUtcHour in 0..MAX_UTC_HOUR) {
            "scheduledUtcHour must be between 0 and $MAX_UTC_HOUR: $scheduledUtcHour"
        }
        val runNowUtc = replicaEvaluationTime.withZone(DateTimeZone.UTC)
        val sameDayCandidate = runNowUtc.withTime(scheduledUtcHour, 0, 0, 0)
        return if (sameDayCandidate.isAfter(runNowUtc)) {
            sameDayCandidate.minusDays(1)
        } else {
            sameDayCandidate
        }
    }

    fun build(
        runId: String,
        scheduledCutoffPlan: PricingDownrankSyncPlan,
        liveReplicaPlan: PricingDownrankSyncPlan,
        maxBatchSize: Int = DEFAULT_MAX_BATCH_SIZE,
    ): PricingDownrankShadowRun {
        require(maxBatchSize >= 1) {
            "maxBatchSize must be at least 1: $maxBatchSize"
        }

        val scheduledCutoffUtc = scheduledCutoffPlan.evaluatedAt.withZone(DateTimeZone.UTC)
        val replicaEvaluationUtc = liveReplicaPlan.evaluatedAt.withZone(DateTimeZone.UTC)
        val sortedEntries = canonicalEntries(scheduledCutoffPlan.activeScoresByProductToken)
        val chunked = sortedEntries.chunked(maxBatchSize)
        val batches = chunked.mapIndexed { batchIndex, entries ->
            PricingDownrankShadowBatch(
                batchIndex = batchIndex,
                totalBatches = chunked.size,
                entries = entries,
            )
        }

        val cutoffActiveTokens = scheduledCutoffPlan.activeScoresByProductToken.keys
        val liveReplicaActiveTokens = liveReplicaPlan.activeScoresByProductToken.keys

        return PricingDownrankShadowRun(
            runId = runId,
            targetSnapshotDate = scheduledCutoffUtc.toLocalDate(),
            scheduledDagCutoffTime = scheduledCutoffUtc,
            replicaEvaluationTime = replicaEvaluationUtc,
            expectedProductCount = sortedEntries.size,
            maxBatchSize = maxBatchSize,
            batches = batches,
            checksumSha256 = sha256Hex(sortedEntries.joinToString("\n")),
            liveReplicaActiveCount = liveReplicaActiveTokens.size,
            liveReplicaLiftedCount = liveReplicaPlan.liftedProductTokens.size,
            cutoffVsLiveAddedCount = (liveReplicaActiveTokens - cutoffActiveTokens).size,
            cutoffVsLiveDroppedCount = (cutoffActiveTokens - liveReplicaActiveTokens).size,
        )
    }

    private fun canonicalEntries(activeScores: Map<Token<PRODUCT>, Long>): List<String> =
        activeScores.entries
            .sortedBy { it.key.id }
            .map { (productToken, score) -> "${productToken.id}:$score" }

    private fun sha256Hex(canonicalPayload: String): String {
        val digest = MessageDigest.getInstance(CHECKSUM_ALGORITHM)
            .digest(canonicalPayload.toByteArray(StandardCharsets.UTF_8))
        return HexFormat.of().formatHex(digest)
    }
}
