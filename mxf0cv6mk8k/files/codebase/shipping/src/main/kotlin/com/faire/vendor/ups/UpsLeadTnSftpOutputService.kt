package com.faire.vendor.ups

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.mapToSet
import com.faire.common.sftp.SftpClient
import com.faire.common.toDateTime
import com.faire.core.env.Env
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.shipments.DbShipmentTrackerAssociation
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentTrackerAssociationQueries
import com.faire.shipments.backend_views.DbShippingShipmentView
import com.faire.shipments.jobs.ups.QueueUpsCustomSolutionInputShipmentsJob
import com.faire.shipments.jobs.ups.UpsLeadTnPersistShipmentFamilyJob
import com.faire.shipments.normalizeForTrackingCodeLookup
import com.faire.vendor.ups.UpsSftpFileTypeExtensions.toFileNameRegex
import com.faire.vendor.ups.UpsSftpFileTypeExtensions.toFilePath
import com.faire.vendor.ups.metrics.UpsLeadTnOutputCsvRowIgnoredMetric
import com.faire.vendor.ups.metrics.UpsLeadTnOutputCsvRowIgnoredMetric.Reason
import com.faire.vendor.ups.metrics.UpsLeadTnOutputCsvRowProcessedMetric
import com.faire.vendor.ups.metrics.UpsLeadTnOutputCsvRowRetryQueuedMetric
import com.faire.vendor.ups.metrics.UpsLeadTnOutputCsvRowRetryQueuedMetric.MissingField
import com.faire.vendor.ups.modules.ForUpsCustomSolution
import com.opencsv.CSVReader
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.io.StringReader

private val logger = Logger.getLogger(ProductArea.SHIPPING)

private const val COLUMN_LEAD_TRACKING_NUMBER = "Lead Tracking Number"
private const val COLUMN_CHILD_TRACKING_NUMBER = "Child Tracking Number"

private val LEAD_TN_OUTPUT_TYPE = DbUpsSftpProcessedFile.Type.LEAD_TN_OUTPUT

@Singleton
internal class UpsLeadTnSftpOutputService @Inject internal constructor(
    private val env: Env,
    private val transactor: Transactor,
    private val dbShipmentTrackerAssociationFactory: DbShipmentTrackerAssociation.Factory,
    private val dbUpsSftpInputShipmentFactory: DbUpsSftpInputShipment.Factory,
    private val dbUpsSftpLeadTnInputShipmentFactory: DbUpsSftpLeadTnInputShipment.Factory,
    private val dbUpsSftpProcessedFileFactory: DbUpsSftpProcessedFile.Factory,
    private val jobPublisher: JobPublisher,
    @ForUpsCustomSolution private val upsSftpClient: SftpClient,
) {
    fun listPendingFiles(): List<String> {
        // Gateway for the whole output pipeline: processFile is only ever reached for a file
        // returned here, so this is the one place the SFTP allowlist needs to be enforced.
        if (!env.canConnectToUpsSftp) return listOf()

        val fileList = upsSftpClient.lsFiles(LEAD_TN_OUTPUT_TYPE.toFilePath())
        val lastProcessed = transactor.callReplicaReadOnly { session ->
            UpsSftpProcessedFileQueries.lastByType(session, LEAD_TN_OUTPUT_TYPE)
        }
        val lastProcessedFileName = lastProcessed?.name ?: ""

        return fileList
            .asSequence()
            .filter { it.matches(LEAD_TN_OUTPUT_TYPE.toFileNameRegex()) }
            .filter { it > lastProcessedFileName }
            .sorted()
            .toList()
    }

    /**
     * Processes one UPS LeadTN output CSV from SFTP.
     *
     * Each row is a lead-tracking-number → child-tracking-number pair. Rows are grouped into
     * families, tracker associations are persisted, and shipments are created or resolved for
     * sibling tracking codes. Newly-created sibling shipments are published via
     * [UpsLeadTnMultiParcelEvent] so backend-orders can link them to the brand order that owns
     * the input shipment.
     */
    fun processFile(fileName: String, now: DateTime): Boolean {
        logger.info(
            message = "Processing LeadTN output file",
            metadata = mapOf("fileName" to fileName),
        )

        val content = upsSftpClient.get(LEAD_TN_OUTPUT_TYPE.toFilePath() + fileName)
        if (content == null) {
            logger.warn(
                message = "LeadTN output file not found on UPS SFTP",
                metadata = mapOf("fileName" to fileName),
            )
            return false
        }

        val parsedCsv = try {
            parseCsv(content, fileName)
        } catch (e: Exception) {
            logger.warn(
                message = "Failed to parse LeadTN output file",
                metadata = mapOf("fileName" to fileName),
                throwable = e,
            )
            return false
        }

        queuePartialRowsForLeadTnInputRetry(parsedCsv.partialRows, now, fileName)

        val families = parsedCsv.completeRows.groupBy({ it.first }, { it.second })
        return families.entries.fold(true) { allSucceeded, (leadTrackingNumberFromCsv, childTrackingNumbers) ->
            try {
                processFamily(leadTrackingNumberFromCsv, childTrackingNumbers, now)
                allSucceeded
            } catch (e: Exception) {
                logger.error(
                    message = "Failed to process LeadTN family",
                    metadata = mapOf(
                        "fileName" to fileName,
                        "leadTrackingNumberFromCsv" to leadTrackingNumberFromCsv,
                        "childTrackingNumbers" to childTrackingNumbers,
                    ),
                    throwable = e,
                )
                false
            }
        }
    }

    fun setLastProcessedFile(fileName: String) {
        transactor.callPrimary { session ->
            dbUpsSftpProcessedFileFactory.create(
                session = session,
                name = fileName,
                type = LEAD_TN_OUTPUT_TYPE,
            )
        }
    }

    private fun processFamily(
        leadTrackingNumberFromCsv: String,
        childTrackingNumbers: List<String>,
        now: DateTime,
    ) {
        val allFamilyTrackingNumbers = (listOf(leadTrackingNumberFromCsv) + childTrackingNumbers).distinct()
        val lookupResult = transactor.callReplicaReadOnly { session ->
            lookupFamilyOnReplica(session, allFamilyTrackingNumbers, now)
        }

        when (lookupResult) {
            LeadTnFamilyLookupResult.NoInputRecord -> {
                logger.warn(
                    message = "No matching input record found for LeadTN family — skipping shipment creation",
                    metadata = mapOf(
                        "leadTrackingNumberFromCsv" to leadTrackingNumberFromCsv,
                        "childTrackingNumbers" to childTrackingNumbers,
                    ),
                )
            }
            is LeadTnFamilyLookupResult.NoInputShipment -> {
                logger.warn(
                    message = "No shipments found for input tracking number — skipping shipment creation and CustomSolution queue",
                    metadata = mapOf(
                        "inputTrackingNumber" to lookupResult.inputTrackingNumber,
                        "leadTrackingNumberFromCsv" to leadTrackingNumberFromCsv,
                    ),
                )
            }
            is LeadTnFamilyLookupResult.Success -> {
                val remainingTrackingNumbers = allFamilyTrackingNumbers.filter {
                    it != lookupResult.inputTrackingNumber
                }

                logger.info(
                    message = "LeadTN output family: decision summary",
                    metadata = mapOf(
                        "leadTrackingNumberFromCsv" to leadTrackingNumberFromCsv,
                        "childTrackingNumbers" to childTrackingNumbers,
                        "mostRecentInputTrackingNumber" to lookupResult.inputTrackingNumber,
                        "inputTrackingNumber" to lookupResult.inputTrackingNumber,
                        "inputShipmentToken" to lookupResult.inputShipment.token,
                        "inputShipmentFulfillmentMethod" to lookupResult.inputShipment.fulfillmentMethod,
                        "inputShipmentBrandOwnerToken" to (lookupResult.inputShipment.brandOwnerToken ?: "none"),
                        "remainingTrackingNumbers" to remainingTrackingNumbers,
                        "existingShipmentTokensByTrackingNumber" to lookupResult.existingShipmentTokensByTrackingNumber,
                    ),
                )
            }
        }

        // Tracker associations stay on MySQL, in their own transaction, apart from the CRDB-bound
        // shipment creation the job below performs.
        transactor.callPrimary { session ->
            persistTrackerAssociations(
                session = session,
                leadTrackingNumberFromCsv = leadTrackingNumberFromCsv,
                childTrackingNumbers = childTrackingNumbers,
                now = now,
            )
        }

        val resolved = (lookupResult as? LeadTnFamilyLookupResult.Success)?.let { success ->
            UpsLeadTnPersistShipmentFamilyJob.ResolvedFamily(
                inputTrackingNumber = success.inputTrackingNumber,
                inputShipment = success.inputShipment.toJobPayload(),
                existingShipmentTokensByTrackingNumber = success.existingShipmentTokensByTrackingNumber
                    .mapValues { (_, tokens) -> tokens.toList() },
            )
        } ?: return

        jobPublisher.publish(
            UpsLeadTnPersistShipmentFamilyJob(
                leadTrackingNumberFromCsv = leadTrackingNumberFromCsv,
                childTrackingNumbers = childTrackingNumbers,
                nowMillis = now.millis,
                resolved = resolved,
            ),
        )
    }

    private fun lookupFamilyOnReplica(
        session: ReadSession,
        allFamilyTrackingNumbers: List<String>,
        now: DateTime,
    ): LeadTnFamilyLookupResult {
        val mostRecentInputRecord = UpsSftpLeadTnInputShipmentQueries
            .findMostRecentSentByTrackingCodes(session, allFamilyTrackingNumbers, now)
            ?: return LeadTnFamilyLookupResult.NoInputRecord

        val inputTrackingNumber = mostRecentInputRecord.trackingCode
        val inputShipments = LeadTnShipmentLookup.findInputShipment(
            session = session,
            trackingCode = inputTrackingNumber,
            shipmentToken = mostRecentInputRecord.shipmentToken,
            now = now,
        )
        if (inputShipments.isEmpty()) {
            return LeadTnFamilyLookupResult.NoInputShipment(inputTrackingNumber)
        }

        val inputShipment = inputShipments.maxBy { it.createdAt }.toLeadTnShipmentReference()
        val remainingTrackingNumbers = allFamilyTrackingNumbers.filter { it != inputTrackingNumber }
        val existingShipmentTokensByTrackingNumber = remainingTrackingNumbers.associateWith { trackingNumber ->
            LeadTnShipmentLookup.findByTrackingCode(session, trackingNumber, now)
                .mapToSet { it.token }
        }

        return LeadTnFamilyLookupResult.Success(
            inputTrackingNumber = inputTrackingNumber,
            inputShipment = inputShipment,
            existingShipmentTokensByTrackingNumber = existingShipmentTokensByTrackingNumber,
        )
    }

    /**
     * Creates a tracker association for each child tracking number that does not already have one.
     * Idempotent: existing associations are read fresh and skipped, so re-processing a family does
     * not write duplicates.
     */
    private fun persistTrackerAssociations(
        session: WriteSession,
        leadTrackingNumberFromCsv: String,
        childTrackingNumbers: List<String>,
        now: DateTime,
    ) {
        val existingChildTrackingNumbers = ShipmentTrackerAssociationQueries.findByMasterTrackingCodeAndCarrier(
            session = session,
            masterTrackingCode = leadTrackingNumberFromCsv,
            carrier = ShipmentCarrier.UPS.easyPostName,
            cutoffDateTime = now.minusMonths(3),
        ).mapToSet { it.childTrackingCode }

        for (childTrackingNumber in childTrackingNumbers) {
            if (childTrackingNumber in existingChildTrackingNumbers) continue
            dbShipmentTrackerAssociationFactory.create(
                session = session,
                carrier = ShipmentCarrier.UPS.easyPostName,
                masterTrackingCode = leadTrackingNumberFromCsv,
                childTrackingCode = childTrackingNumber,
            )
        }
    }

    /**
     * Queues child tracking numbers for the CustomSolution SFTP pipeline in its own MySQL-routed
     * transaction, decoupled from the shipping-owned writes that resolved the shipment tokens.
     * Skips tracking numbers that are already queued, so re-delivery of the job is idempotent.
     */
    fun queueCustomSolutionInputShipments(job: QueueUpsCustomSolutionInputShipmentsJob) {
        val entriesToQueue = job.entries.filter { it.shipmentTokens.isNotEmpty() }
        if (entriesToQueue.isEmpty()) return

        transactor.callPrimary { session ->
            val alreadyQueuedTrackingNumbers = UpsSftpInputShipmentQueries
                .findPendingByTrackingCodes(session, job.entries.map { it.trackingCode })
                .mapToSet { it.trackingCode }

            val dueAt = job.nowMillis.toDateTime()
            for (entry in entriesToQueue) {
                if (entry.trackingCode in alreadyQueuedTrackingNumbers) continue
                for (shipmentToken in entry.shipmentTokens) {
                    dbUpsSftpInputShipmentFactory.create(
                        session = session,
                        shipmentToken = shipmentToken,
                        trackingCode = entry.trackingCode,
                        dueAt = dueAt,
                    )
                }
            }
        }
    }

    private fun queuePartialRowsForLeadTnInputRetry(
        partialRows: List<UpsLeadTnOutputPartialRow>,
        now: DateTime,
        fileName: String,
    ) {
        if (partialRows.isEmpty()) return

        transactor.callPrimary { session ->
            for (partialRow in partialRows) {
                dbUpsSftpLeadTnInputShipmentFactory.create(
                    session = session,
                    trackingCode = partialRow.trackingCode,
                    dueAt = now,
                    isRetry = true,
                )
                logger.info(
                    message = "Queued LeadTN input retry for partial UPS output row",
                    metadata = mapOf(
                        "fileName" to fileName,
                        "trackingCode" to partialRow.trackingCode,
                        "missingField" to partialRow.missingField.name,
                    ),
                )
                UpsLeadTnOutputCsvRowRetryQueuedMetric.record(partialRow.missingField)
            }
        }
    }

    private fun parseCsv(content: String, fileName: String): UpsLeadTnOutputParsedCsv {
        val lines = CSVReader(StringReader(content)).readAll()
        if (lines.isEmpty()) return UpsLeadTnOutputParsedCsv()

        val header = lines[0]
        val columnNameToIndex = header.withIndex().associate { it.value to it.index }

        val leadTnIndex = columnNameToIndex[COLUMN_LEAD_TRACKING_NUMBER]
        val childTnIndex = columnNameToIndex[COLUMN_CHILD_TRACKING_NUMBER]

        if (leadTnIndex == null || childTnIndex == null) {
            error("LeadTN output CSV missing required columns")
        }

        val completeRows = mutableListOf<Pair<String, String>>()
        val partialRows = mutableListOf<UpsLeadTnOutputPartialRow>()

        for (i in 1 until lines.size) {
            val line = lines[i]
            val leadTn = line.getOrNull(leadTnIndex)?.normalizeForTrackingCodeLookup()?.takeIf { it.isNotEmpty() }
            val childTn = line.getOrNull(childTnIndex)?.normalizeForTrackingCodeLookup()?.takeIf { it.isNotEmpty() }
            when {
                leadTn != null && childTn != null -> {
                    UpsLeadTnOutputCsvRowProcessedMetric.record()
                    completeRows.add(leadTn to childTn)
                }
                leadTn == null && childTn == null -> {
                    logger.warn(
                        message = "Skipping LeadTN output CSV row: both tracking numbers are empty",
                        metadata = mapOf("fileName" to fileName),
                    )
                    UpsLeadTnOutputCsvRowIgnoredMetric.record(Reason.BOTH_VALUES_EMPTY)
                }
                leadTn == null -> {
                    partialRows.add(
                        UpsLeadTnOutputPartialRow(
                            trackingCode = childTn!!,
                            missingField = MissingField.LEAD_TRACKING_NUMBER,
                        ),
                    )
                }
                else -> {
                    partialRows.add(
                        UpsLeadTnOutputPartialRow(
                            trackingCode = leadTn,
                            missingField = MissingField.CHILD_TRACKING_NUMBER,
                        ),
                    )
                }
            }
        }

        return UpsLeadTnOutputParsedCsv(
            completeRows = completeRows,
            partialRows = partialRows,
        )
    }
}

private sealed interface LeadTnFamilyLookupResult {
    data object NoInputRecord : LeadTnFamilyLookupResult

    data class NoInputShipment(
        val inputTrackingNumber: String,
    ) : LeadTnFamilyLookupResult

    data class Success(
        val inputTrackingNumber: String,
        val inputShipment: LeadTnShipmentReference,
        val existingShipmentTokensByTrackingNumber: Map<String, Set<Token<SHIPMENT>>>,
    ) : LeadTnFamilyLookupResult
}

private fun DbShippingShipmentView.toLeadTnShipmentReference(): LeadTnShipmentReference {
    return LeadTnShipmentReference(
        token = token,
        isShipWithFaire = isShipWithFaire,
        fulfillmentMethod = fulfillmentMethod,
        brandCurrency = brandCurrency,
        retailerCurrency = retailerCurrency,
        brandOwnerToken = brandOwnerToken(),
        originAddressToken = originAddressToken,
        destinationAddressToken = destinationAddressToken,
    )
}

private fun LeadTnShipmentReference.toJobPayload(): UpsLeadTnPersistShipmentFamilyJob.InputShipment {
    return UpsLeadTnPersistShipmentFamilyJob.InputShipment(
        token = token,
        isShipWithFaire = isShipWithFaire,
        fulfillmentMethodName = fulfillmentMethod.name,
        brandCurrencyCode = brandCurrency?.code,
        retailerCurrencyCode = retailerCurrency?.code,
        brandOwnerToken = brandOwnerToken,
        originAddressToken = originAddressToken,
        destinationAddressToken = destinationAddressToken,
    )
}

private data class UpsLeadTnOutputParsedCsv(
    val completeRows: List<Pair<String, String>> = listOf(),
    val partialRows: List<UpsLeadTnOutputPartialRow> = listOf(),
)

private data class UpsLeadTnOutputPartialRow(
    val trackingCode: String,
    val missingField: MissingField,
)
