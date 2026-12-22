package com.faire.vendor.ups

import com.faire.common.sftp.SftpClient
import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import com.faire.settings.ShipmentSetting
import com.faire.shipments.normalizeForTrackingCodeLookup
import com.faire.vendor.ups.UpsLeadTnSkipDecider.Decision
import com.faire.vendor.ups.metrics.UpsLeadTnInputTrackingCodeExpiredMetric
import com.faire.vendor.ups.metrics.UpsLeadTnInputUniqueRetryMetric
import com.faire.vendor.ups.modules.ForUpsCustomSolution
import com.opencsv.CSVWriter
import com.opencsv.ICSVWriter.DEFAULT_LINE_END
import com.opencsv.ICSVWriter.DEFAULT_SEPARATOR
import com.opencsv.ICSVWriter.NO_ESCAPE_CHARACTER
import com.opencsv.ICSVWriter.NO_QUOTE_CHARACTER
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okio.Buffer
import org.joda.time.DateTime
import java.io.OutputStreamWriter

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class UpsLeadTnSftpService @Inject internal constructor(
    private val clock: Clock,
    private val env: Env,
    private val settings: Settings,
    private val transactor: Transactor,
    @ForUpsCustomSolution private val upsSftpClient: SftpClient,
) {
    fun sendLeadTnInputFile() {
        val now = clock.currentDateTime()
        val delayHours = settings.get(ShipmentSetting.UPS_LEAD_TN_SFTP_INPUT_UPLOAD_DELAY_HOURS)
        val cutoffTime = now.minusHours(delayHours)

        val pendingEntries = transactor.callReplicaReadOnly { session ->
            UpsSftpLeadTnInputShipmentQueries.findPending(session, cutoffTime)
        }

        if (pendingEntries.isEmpty()) {
            logger.info("No LeadTN files to send at $now")
            return
        }

        val pendingTrackingCodes = pendingEntries.map { it.trackingCode }

        // Retry entries whose original submission is older than 3 days have passed the
        // cost-finalization deadline and must not be uploaded — mark them EXPIRED instead.
        val expiredTrackingCodes = transactor.callReplicaReadOnly { session ->
            resolveExpiredRetryCodes(session, pendingTrackingCodes, retryCutoff = now.minusDays(3))
        }

        val activeEntries = pendingEntries.filter { it.trackingCode !in expiredTrackingCodes }
        val trackingCodeToShipmentToken = activeEntries
            .mapNotNull { entry -> entry.shipmentToken?.let { entry.trackingCode to it } }
            .toMap()
        val activeTrackingCodes = activeEntries.map { it.trackingCode }.distinct()

        // Use [UpsLeadTnSkipDecider] to decide per-tracking-code whether to upload. The
        // decision itself is pure; the side effect (error log when no matching shipment was
        // found) lives here.
        //
        // Queue rows created from brand-order shipment events carry shipment_token for an indexed
        // lookup. Legacy rows and retry entries without a token fall back to whitespace-insensitive
        // tracking code matching until all rows are backfilled.
        val (skippedTrackingCodes, trackingCodesToWrite) = transactor.callReplicaReadOnly { session ->
            activeTrackingCodes.asSequence().partition { trackingCode ->
                val snapshots = LeadTnShipmentLookup
                    .findInputShipment(
                        session = session,
                        trackingCode = trackingCode,
                        shipmentToken = trackingCodeToShipmentToken[trackingCode],
                        now = now,
                    )
                    .asSequence()
                    .map { shipment ->
                        UpsLeadTnSkipDecider.ShipmentSnapshot(
                            trackingCodeHasAssociatedShipments = shipment.trackingCodeHasAssociatedShipments,
                            recencyKey = shipment.trackingCodeUpdatedAt ?: shipment.createdAt,
                        )
                    }
                    .toList()
                when (UpsLeadTnSkipDecider.decide(snapshots)) {
                    Decision.Skip -> true
                    Decision.Upload -> false
                    Decision.NoMatchingShipment -> {
                        // The queue row was created from a real shipment, and the recency
                        // window is 6 months, so finding nothing here means we lost the
                        // shipment between queue creation and now. Surface as an error so
                        // the underlying bug gets investigated; still upload.
                        logger.error(
                            message = "No shipment found for queued LeadTN tracking code",
                            metadata = mapOf("custom.trackingCode" to trackingCode),
                        )
                        false
                    }
                }
            }
        }

        if (skippedTrackingCodes.isNotEmpty()) {
            logger.info(
                message = "Skipping LeadTN tracking codes with no associated shipments",
                metadata = mapOf("custom.skippedCount" to skippedTrackingCodes.size),
            )
        }

        val uniqueTrackingCodesToWrite = trackingCodesToWrite.distinct()
        val uniqueRetryTrackingCodes = transactor.callReplicaReadOnly { session ->
            UpsSftpLeadTnInputShipmentQueries
                .findUniquePendingRetryTrackingCodes(session, uniqueTrackingCodesToWrite, now.minusDays(3))
        }
        if (uniqueTrackingCodesToWrite.isNotEmpty()) {
            logger.info(
                message = "Uploading LeadTN input tracking codes to UPS SFTP",
                metadata = mapOf("custom.uniqueTrackingCodesWritten" to uniqueTrackingCodesToWrite.size),
            )
            val buffer = Buffer()
            val writer = OutputStreamWriter(buffer.outputStream())
            // UPS designed the LeadTN SFTP intake to expect line-feed (LF) line endings and no
            // surrounding quotes on values, which is intentionally different from the
            // CustomSolution SFTP intake (RFC4180_LINE_END + DEFAULT_QUOTE_CHARACTER). Don't
            // change this without coordinating with UPS.
            val csvWriter = CSVWriter(
                writer,
                DEFAULT_SEPARATOR,
                NO_QUOTE_CHARACTER,
                NO_ESCAPE_CHARACTER,
                DEFAULT_LINE_END,
            )
            csvWriter.writeNext(arrayOf("TRACKING_CODE"))
            csvWriter.writeAll(
                uniqueTrackingCodesToWrite.map { arrayOf(it.normalizeForTrackingCodeLookup()) },
            )
            csvWriter.flush()
            val content = buffer.readUtf8()

            if (env.canConnectToUpsSftp) {
                upsSftpClient.put(
                    filename = LEAD_TN_INPUT_PATH + getInputFileName(now),
                    content = content,
                )
            }
        }

        // Flush every entry we processed out of PENDING so it isn't revisited:
        // - EXPIRED: retry entries whose original submission is past the 3-day deadline
        // - SKIPPED: confirmed single-parcel at upload time (hasAssociatedShipments = false)
        // - SENT + sentAt: uploaded to UPS SFTP
        val skippedSet = skippedTrackingCodes.toSet()
        transactor.runBulkOnChunkedList(pendingTrackingCodes) { session, chunk ->
            for (shipment in UpsSftpLeadTnInputShipmentQueries.findPendingByTrackingCodes(session, chunk)) {
                when {
                    shipment.isRetry && shipment.trackingCode in expiredTrackingCodes -> shipment.setExpired()
                    shipment.trackingCode in skippedSet -> shipment.setSkipped()
                    else -> shipment.setSent(now)
                }
            }
        }

        // Log and record after the DB write commits so neither fires for rows that remain
        // PENDING due to a transient SFTP or persistence failure.
        if (expiredTrackingCodes.isNotEmpty()) {
            logger.info(
                message = "LeadTN retry entries exceeded 3-day deadline — marked EXPIRED",
                metadata = mapOf("custom.expiredCount" to expiredTrackingCodes.size),
            )
            UpsLeadTnInputTrackingCodeExpiredMetric.record(expiredTrackingCodes.size)
        }
        if (uniqueRetryTrackingCodes.isNotEmpty()) {
            logger.info(
                message = "LeadTN input unique retries uploaded to UPS SFTP",
                metadata = mapOf("custom.uniqueRetryCount" to uniqueRetryTrackingCodes.size),
            )
            UpsLeadTnInputUniqueRetryMetric.record(uniqueRetryTrackingCodes.size)
        }
    }

    private fun resolveExpiredRetryCodes(
        session: ReadSession,
        pendingTrackingCodes: List<String>,
        retryCutoff: DateTime,
    ): Set<String> {
        val retryCodes = UpsSftpLeadTnInputShipmentQueries
            .findPendingRetryTrackingCodes(session, pendingTrackingCodes)
        if (retryCodes.isEmpty()) return setOf()
        val codesWithRecentOriginals = UpsSftpLeadTnInputShipmentQueries
            .findTrackingCodesWithRecentOriginals(session, retryCodes, retryCutoff)
        return retryCodes.filter { it !in codesWithRecentOriginals }.toSet()
    }

    companion object {
        internal const val LEAD_TN_INPUT_PATH = "/LeadTN/TokenIN/"

        fun getInputFileName(time: DateTime): String = "IN-${UpsDateFormatters.SFTP_FILE_NAME_FORMATTER.print(time)}.csv"
    }
}
