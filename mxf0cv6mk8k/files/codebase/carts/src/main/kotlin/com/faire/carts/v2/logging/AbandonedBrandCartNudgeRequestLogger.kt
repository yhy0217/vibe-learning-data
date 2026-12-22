package com.faire.carts.v2.logging

import com.faire.carts.CoreCartSetting.ENABLE_ABANDONED_BRAND_CART_NUDGE_LOGGING_261116
import com.faire.carts.v2.AbandonedBrandCartNudgeTrafficChecker
import com.faire.core.firehose.BatchedKinesisFirehoseRecorder
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.UUID
import java.util.concurrent.ExecutorService

private val logger = Logger.getLogger(ProductArea.CART)
private val slowLogger = SlowLogger(logger)

@Singleton
internal class AbandonedBrandCartNudgeRequestLogger @Inject constructor(
    private val requestRecorder: AbandonedBrandCartNudgeRequestRecorder,
    private val candidateRecorder: AbandonedBrandCartNudgeCandidateRecorder,
    private val settings: Settings,
    private val trafficChecker: AbandonedBrandCartNudgeTrafficChecker,
    @ForAbandonedBrandCartNudgeLogging private val executor: ExecutorService,
) {
    fun record(sessionData: SessionData, input: AbandonedBrandCartNudgeLogInput): String? {
        if (!shouldRecord(sessionData)) return null

        val nudgeRequestId = UUID.randomUUID().toString()
        executor.execute { publish(input, nudgeRequestId) }
        return nudgeRequestId
    }

    private fun shouldRecord(sessionData: SessionData): Boolean {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return false
        return settings.get(retailerSessionData, ENABLE_ABANDONED_BRAND_CART_NUDGE_LOGGING_261116) &&
            trafficChecker.isRetailerTraffic(sessionData)
    }

    private fun publish(input: AbandonedBrandCartNudgeLogInput, nudgeRequestId: String) {
        try {
            val records = AbandonedBrandCartNudgeLogRecordsBuilder.build(input, nudgeRequestId)
            requestRecorder.addRecord(records.request)
            records.candidates.chunked(BatchedKinesisFirehoseRecorder.MAX_BATCH_RECORDS_ALLOWED).forEach { chunk ->
                candidateRecorder.addRecords(chunk)
            }
        } catch (e: Exception) {
            slowLogger.error(
                key = "abandoned-brand-cart-nudge-record-failed",
                throwable = e,
                messageSupplier = { "Failed to record abandoned brand cart nudge request" },
                metadataSupplier = { CustomLogDetails.metadata("nudgeRequestId" to nudgeRequestId) },
            )
        }
    }
}
