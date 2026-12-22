package com.faire.fulfillment.jobs

import com.faire.common.Randoms
import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_CENTER
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.shipping.InboundShipmentPackageType.PackageType
import com.faire.proto.shipping.InboundShipmentPackagingStrategy.PackagingStrategy
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipping.fulfillment.jobs.InboundShipmentSubmitJob
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipment.SubmissionError
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentContainer
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentStatusChange
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentInboundShipmentRejectionCode
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCenterQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentContainerQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentQueries
import com.faire.shipping.fulfillment.service.FulfillmentCreateInboundShipmentContainer
import com.faire.shipping.fulfillment.service.FulfillmentCreateInboundShipmentItem
import com.faire.shipping.fulfillment.service.FulfillmentCreateInboundShipmentRequest
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentIngestor
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentItemQueries
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentResponse
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentTrackingRequestBuilder
import com.faire.shipping.fulfillment.service.FulfillmentUpdateInboundShipmentTrackingRequest
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient
import com.faire.shipping.fulfillment.service.FulfillmentVendorClientException
import com.faire.shipping.fulfillment.service.RateLimitedRetryScheduler
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.LocalDate

private val logger = Logger.getLogger(ProductArea.FULFILLMENT_INBOUND)

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class InboundShipmentSubmitJobHandler @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val fulfillmentVendorClient: FulfillmentVendorClient,
    private val fulfillmentInboundShipmentIngestor: FulfillmentInboundShipmentIngestor,
    private val dbFulfillmentInboundShipmentStatusChangeFactory: DbFulfillmentInboundShipmentStatusChange.Factory,
    private val clock: Clock,
    private val randoms: Randoms,
) : JobHandler<InboundShipmentSubmitJob> {
    override fun handle(job: InboundShipmentSubmitJob): JobRun {
        val inboundShipment = readInboundShipment(job)
        if (inboundShipment.status != Status.SUBMITTED) {
            return JobRun.skip("Inbound shipment ${job.inboundShipmentToken} is not waiting to be sent to the vendor")
        }
        val fulfillmentCenterToken = inboundShipment.fulfillmentCenterToken
            ?: return abortIncomplete(job, "no fulfillment center")
        val expectedArrivalDate = inboundShipment.expectedArrivalDate
            ?: return abortIncomplete(job, "no expected arrival date")
        val containers = inboundShipment.containers
            ?: return abortIncomplete(job, "an item with no vendor inventory id")
        if (containers.isEmpty() || containers.any { it.items.isEmpty() }) {
            return abortIncomplete(job, "no containers or a container with no items")
        }

        val createRequest = FulfillmentCreateInboundShipmentRequest(
            packageType = inboundShipment.packageType,
            packagingStrategy = inboundShipment.packagingStrategy,
            expectedArrivalDate = expectedArrivalDate,
            purchaseOrderNumber = inboundShipment.purchaseOrderNumber,
            containers = containers,
        )
        val vendorFulfillmentCenterId = findVendorFulfillmentCenterId(fulfillmentCenterToken)
        val createdInboundShipment = try {
            createInVendor(job, vendorFulfillmentCenterId, createRequest)
        } catch (e: FulfillmentVendorClientException.RateLimited) {
            return RateLimitedRetryScheduler.deferRetry(e, randoms)
        } catch (e: FulfillmentVendorClientException.TemporarilyUnavailable) {
            return RateLimitedRetryScheduler.deferRetry(e, randoms)
        } catch (e: FulfillmentVendorClientException.InboundShipmentRejected) {
            if (markFailedIfSubmitted(job, e.rejectionCodes)) {
                logRejection(job, e)
            }
            return JobRun.done("ShipBob rejected inbound shipment ${job.inboundShipmentToken}: ${e.rejectionCodes}")
        } catch (e: RuntimeException) {
            return leaveSubmitted(
                job = job,
                cause = e,
                message = "ShipBob create for an inbound shipment ended without a clear outcome, leaving it SUBMITTED",
                metadata = shipmentMetadata(job),
            )
        }

        val sentToVendor = try {
            markSentToVendorIfSubmitted(job, createdInboundShipment)
        } catch (e: RuntimeException) {
            return leaveSubmitted(
                job = job,
                cause = e,
                message = "ShipBob created an inbound shipment but saving its id failed; attach the id by hand",
                metadata = vendorIdMetadata(job, createdInboundShipment.vendorId),
            )
        }

        return try {
            if (sentToVendor) {
                sendTrackingToVendor(job, createdInboundShipment.vendorId, inboundShipment.trackingRequest)
                fulfillmentInboundShipmentIngestor.fetchContainersAndCreateOrUpdate(
                    brandToken = job.brandToken,
                    fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                    inboundShipments = listOf(createdInboundShipment),
                )
            } else {
                logger.error(
                    message = "Vendor created a second inbound shipment after another run sent it; cancel it in the vendor",
                    metadata = mapOf(
                        "inboundShipmentToken" to job.inboundShipmentToken.id,
                        "externalId" to createdInboundShipment.vendorId,
                    ),
                )
            }
            JobRun.done()
        } catch (e: FulfillmentVendorClientException.RateLimited) {
            RateLimitedRetryScheduler.deferRetry(e, randoms)
        }
    }

    private fun abortIncomplete(job: InboundShipmentSubmitJob, missing: String): JobRun =
        JobRun.abort("Inbound shipment ${job.inboundShipmentToken} cannot be sent to the vendor: it has $missing")

    private fun readInboundShipment(job: InboundShipmentSubmitJob): InboundShipmentData =
        transactor.callPrimaryReadOnly { session ->
            val dbInboundShipment = FulfillmentInboundShipmentQueries.findByToken(session, job.inboundShipmentToken)
            val dbContainers = FulfillmentInboundShipmentContainerQueries
                .findByInboundShipmentToken(session, job.inboundShipmentToken)
                .sortedBy { it.containerNumber }
            InboundShipmentData(
                status = dbInboundShipment.status,
                fulfillmentCenterToken = dbInboundShipment.fulfillmentCenterToken,
                expectedArrivalDate = dbInboundShipment.expectedArrivalDate,
                packageType = dbInboundShipment.packageType,
                packagingStrategy = dbInboundShipment.packagingStrategy,
                purchaseOrderNumber = dbInboundShipment.purchaseOrderNumber,
                containers = toCreateContainersOrNull(session, job.inboundShipmentToken, dbContainers),
                trackingRequest = dbContainers.firstOrNull()?.carrier?.takeIf { it.isNotBlank() }?.let { carrierName ->
                    FulfillmentInboundShipmentTrackingRequestBuilder.build(session, carrierName, dbContainers)
                },
            )
        }

    private fun toCreateContainersOrNull(
        session: ReadSession,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        dbContainers: List<DbFulfillmentInboundShipmentContainer>,
    ): List<FulfillmentCreateInboundShipmentContainer>? {
        val dbItemsByContainerToken = FulfillmentInboundShipmentItemQueries
            .findByInboundShipmentToken(session, inboundShipmentToken)
            .groupBy { it.inboundShipmentContainerToken }
        return dbContainers
            .map { dbContainer ->
                FulfillmentCreateInboundShipmentContainer(
                    trackingCode = dbContainer.trackingCode,
                    items = dbItemsByContainerToken[dbContainer.token].orEmpty().map { dbItem ->
                        FulfillmentCreateInboundShipmentItem(
                            vendorInventoryId = dbItem.vendorInventoryId ?: return null,
                            quantity = dbItem.expectedQuantity,
                        )
                    },
                )
            }
    }

    private fun findVendorFulfillmentCenterId(fulfillmentCenterToken: Token<FULFILLMENT_CENTER>): String =
        transactor.callReplicaReadOnly { session ->
            FulfillmentCenterQueries.findByToken(session, fulfillmentCenterToken).externalFulfillmentCenterId
        }

    private fun createInVendor(
        job: InboundShipmentSubmitJob,
        vendorFulfillmentCenterId: String,
        request: FulfillmentCreateInboundShipmentRequest,
    ): FulfillmentInboundShipmentResponse {
        return fulfillmentVendorClient.createInboundShipment(
            brandToken = job.brandToken,
            vendorFulfillmentCenterId = vendorFulfillmentCenterId,
            request = request,
        )
    }

    private fun sendTrackingToVendor(
        job: InboundShipmentSubmitJob,
        vendorId: String,
        trackingRequest: FulfillmentUpdateInboundShipmentTrackingRequest?,
    ) {
        trackingRequest ?: return
        try {
            fulfillmentVendorClient.updateInboundShipmentTracking(
                brandToken = job.brandToken,
                vendorId = vendorId,
                request = trackingRequest,
            )
        } catch (e: FulfillmentVendorClientException.InboundShipmentTrackingRejected) {
            logger.warn(
                message = "ShipBob rejected the box tracking for an inbound shipment, leaving it AWAITING without the carrier",
                metadata = vendorIdMetadata(job, vendorId),
                throwable = e,
            )
        } catch (e: FulfillmentVendorClientException.RateLimited) {
            logger.error(
                message = "ShipBob rate limited the box tracking for an inbound shipment, leaving it AWAITING without the carrier",
                metadata = vendorIdMetadata(job, vendorId),
                throwable = e,
            )
        } catch (e: FulfillmentVendorClientException) {
            logTrackingOutcomeUnclear(job, vendorId, e)
        } catch (e: IllegalStateException) {
            logTrackingOutcomeUnclear(job, vendorId, e)
        }
    }

    private fun logTrackingOutcomeUnclear(job: InboundShipmentSubmitJob, vendorId: String, cause: RuntimeException) {
        logger.error(
            message = "ShipBob box tracking update for an inbound shipment failed, it may be missing the carrier",
            metadata = vendorIdMetadata(job, vendorId),
            throwable = cause,
        )
    }

    private fun vendorIdMetadata(job: InboundShipmentSubmitJob, vendorId: String): Map<String, Any> =
        shipmentMetadata(job) + CustomLogDetails.metadata("externalId" to vendorId)

    private fun markSentToVendorIfSubmitted(
        job: InboundShipmentSubmitJob,
        createdInboundShipment: FulfillmentInboundShipmentResponse,
    ): Boolean = transactor.callPrimary { session ->
        val dbInboundShipment = FulfillmentInboundShipmentQueries.findByTokenForUpdate(
            session = session,
            token = job.inboundShipmentToken,
        )
        if (dbInboundShipment.status != Status.SUBMITTED) {
            return@callPrimary false
        }

        dbInboundShipment.markSentToVendor(
            vendorId = createdInboundShipment.vendorId,
            boxLabelsUri = createdInboundShipment.boxLabelsUri,
        )
        dbFulfillmentInboundShipmentStatusChangeFactory.create(
            session = session,
            inboundShipmentToken = job.inboundShipmentToken,
            fromStatus = Status.SUBMITTED,
            toStatus = Status.AWAITING,
            recordedAt = clock.currentInstant(),
        )
        session.update(dbInboundShipment)
        true
    }

    private fun markFailedIfSubmitted(
        job: InboundShipmentSubmitJob,
        rejectionCodes: List<FulfillmentInboundShipmentRejectionCode>,
    ): Boolean = transactor.callPrimary { session ->
        val dbInboundShipment = FulfillmentInboundShipmentQueries.findByTokenForUpdate(
            session = session,
            token = job.inboundShipmentToken,
        )
        if (dbInboundShipment.status != Status.SUBMITTED) {
            return@callPrimary false
        }

        dbInboundShipment.markSubmissionFailed(
            submissionError = SubmissionError(issues = rejectionCodes.map { SubmissionError.Issue(code = it) }),
            failedAt = clock.currentDateTime(),
        )
        dbFulfillmentInboundShipmentStatusChangeFactory.create(
            session = session,
            inboundShipmentToken = job.inboundShipmentToken,
            fromStatus = Status.SUBMITTED,
            toStatus = Status.FAILED,
            recordedAt = clock.currentInstant(),
        )
        session.update(dbInboundShipment)
        true
    }

    private fun logRejection(job: InboundShipmentSubmitJob, rejected: FulfillmentVendorClientException.InboundShipmentRejected) {
        val metadata = shipmentMetadata(job) + CustomLogDetails.metadata(
            "rejectionCodes" to rejected.rejectionCodes.joinToString(","),
            "vendorError" to rejected.message,
        )
        if (FulfillmentInboundShipmentRejectionCode.UNRECOGNIZED_REJECTION in rejected.rejectionCodes) {
            logger.error(message = "ShipBob rejected an inbound shipment for a reason the brand can't fix", metadata = metadata)
        } else {
            logger.warn(message = "ShipBob rejected an inbound shipment", metadata = metadata)
        }
    }

    private fun leaveSubmitted(
        job: InboundShipmentSubmitJob,
        cause: RuntimeException,
        message: String,
        metadata: Map<String, Any>,
    ): JobRun {
        logger.error(message = message, throwable = cause, metadata = metadata)
        return JobRun.done("Inbound shipment ${job.inboundShipmentToken}: $message")
    }

    private fun shipmentMetadata(job: InboundShipmentSubmitJob): Map<String, Any> =
        mapOf(LogMetadataKeys.BRAND_TOKEN to job.brandToken.id) +
            CustomLogDetails.metadata("inboundShipmentToken" to job.inboundShipmentToken.id)

    private data class InboundShipmentData(
        val status: Status,
        val fulfillmentCenterToken: Token<FULFILLMENT_CENTER>?,
        val expectedArrivalDate: LocalDate?,
        val packageType: PackageType,
        val packagingStrategy: PackagingStrategy,
        val purchaseOrderNumber: String?,
        val containers: List<FulfillmentCreateInboundShipmentContainer>?,
        val trackingRequest: FulfillmentUpdateInboundShipmentTrackingRequest?,
    )
}
