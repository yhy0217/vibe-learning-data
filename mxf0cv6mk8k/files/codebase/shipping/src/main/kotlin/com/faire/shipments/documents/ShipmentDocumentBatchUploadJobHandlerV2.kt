package com.faire.shipments.documents

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.SHIPMENT_DOCUMENT_BATCH
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.invariant.Invariant
import com.faire.core.time.Clock
import com.faire.persistence.MigratingEntityRouter
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.backend_views.ShipmentRoutingKeyResolver
import com.faire.shipments.documents.ShipmentDocumentService.ShipmentDocumentUploadMetaData
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.SHIPPING)

/**
 * Job to upload shipment document batch's files to a carrier.
 */
internal data class ShipmentDocumentBatchUploadJobV2(
    val shipmentTokens: List<Token<TokenType.SHIPMENT>>,
    val shipFromCountry: Country,
    val carrier: ShipmentCarrier,
    val shipmentDocumentBatchToken: Token<SHIPMENT_DOCUMENT_BATCH>,
    val expectedShipDate: DateTime,
    val brandOrderToken: Token<BRAND_ORDER>? = null,
    val carrierUploadDelayMinutes: Int = 0,
) : MqJob

/**
 * Handler of [ShipmentDocumentBatchUploadJobV2].
 */
@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShipmentDocumentBatchUploadJobHandlerV2 @Inject constructor(
    private val shipmentDocumentService: ShipmentDocumentService,
    private val jobPublisher: JobPublisher,
    private val clock: Clock,
    private val migratingEntityRouter: MigratingEntityRouter,
    private val shipmentRoutingKeyResolver: ShipmentRoutingKeyResolver,
    invariantFactory: Invariant.Factory,
) : JobHandler<ShipmentDocumentBatchUploadJobV2> {
    private val invariant = invariantFactory.create(logger)

    override fun handle(job: ShipmentDocumentBatchUploadJobV2): JobRun {
        if (job.carrierUploadDelayMinutes != 0) {
            jobPublisher.delayedPublish(
                job = job.copy(carrierUploadDelayMinutes = 0),
                publishAt = clock.currentDateTime().plusMinutes(job.carrierUploadDelayMinutes),
            )
            return JobRun.done()
        }

        val owners = shipmentRoutingKeyResolver.resolveOwnerTokens(job.shipmentTokens).values.toSet()
        if (owners.size > 1) {
            invariant.recordInvariantViolationWithKey(
                "shipment-document-batch-upload-multiple-owners",
                "Shipments in a document batch must belong to a single owner to route",
                logMetadata = mapOf(
                    "shipmentDocumentBatchToken" to job.shipmentDocumentBatchToken.id,
                    "ownerCount" to owners.size,
                ),
            )
        }
        val owner = owners.singleOrNull()
        if (owner != null) {
            migratingEntityRouter.route(MainShippingDbMigrationConfiguration, owner)
        }

        shipmentDocumentService.uploadDocuments(
            carrier = job.carrier,
            shipmentDocumentBatchToken = job.shipmentDocumentBatchToken,
            shipmentDocumentUploadMetaData = ShipmentDocumentUploadMetaData(
                shipmentTokens = job.shipmentTokens,
                shipFromCountry = job.shipFromCountry,
                expectedShipDate = job.expectedShipDate,
                brandOrderToken = job.brandOrderToken,
            ),
        )

        return JobRun.done()
    }
}
