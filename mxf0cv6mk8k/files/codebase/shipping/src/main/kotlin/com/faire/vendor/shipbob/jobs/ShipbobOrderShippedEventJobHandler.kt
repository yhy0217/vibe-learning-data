package com.faire.vendor.shipbob.jobs

import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.toToken
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.jobs.ShipbobOrderShippedEventJob
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentRequestQueries
import com.faire.shipping.fulfillment.service.FulfillmentShipmentEventsService.ShippedFulfillmentShipment
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentShipmentCreateLock
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentShipmentCreator
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentShipmentCreator.CreateResult
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentShipmentMapper
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentCostCalculator
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentCostFetcher
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentCreationContextLoader
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentTrackingSyncChecker
import com.faire.shipping.fulfillment.service.shipbob.ShipbobSourceOrder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobOrderShippedEventJobHandler @Inject constructor(
    private val shipbobFulfillmentShipmentCreator: ShipbobFulfillmentShipmentCreator,
    private val shipbobShipmentCreationContextLoader: ShipbobShipmentCreationContextLoader,
    private val shipbobShipmentTrackingSyncChecker: ShipbobShipmentTrackingSyncChecker,
    private val shipbobShipmentCostFetcher: ShipbobShipmentCostFetcher,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val jobLocker: JobLocker,
) : JobHandler<ShipbobOrderShippedEventJob> {

    override fun handle(job: ShipbobOrderShippedEventJob): JobRun {
        val fulfillmentRequestTokenStringFromWebhook = job.event.payload.referenceId
            ?: error("Received shipbob order.shipped webhook with null order-level referenceId")
        logger.info(
            "Processing ShipBob SHIPPED webhook",
            mapOf(
                "fulfillmentRequestToken" to fulfillmentRequestTokenStringFromWebhook,
                "shipbobOrderId" to job.event.payload.id.toString(),
                "orderNumber" to job.event.payload.orderNumber.toString(),
                "status" to job.event.payload.status.toString(),
                "shipmentCount" to (job.event.payload.shipments?.size ?: 0).toString(),
            ),
        )
        val fulfillmentRequestToken = fulfillmentRequestTokenStringFromWebhook.toToken<FULFILLMENT_REQUEST>()

        val fulfillmentOrderToken = transactor.callPrimaryReadOnly { session ->
            FulfillmentRequestQueries.findByTokenOrNull(session, fulfillmentRequestToken)?.fulfillmentOrderToken
        } ?: error("No fulfillment order found for fulfillment request ${fulfillmentRequestToken.id}")

        val context = shipbobShipmentCreationContextLoader.load(fulfillmentRequestToken)
        val sourceOrder = context.sourceOrder

        if (
            sourceOrder is ShipbobSourceOrder.BrandOrder &&
            !shipbobShipmentTrackingSyncChecker.isEnabled(sourceOrder.brandToken)
        ) {
            logger.info(
                "Skipping shipment tracking webhook - SHIPMENT_TRACKING_SYNC not enabled",
                mapOf(
                    "brandToken" to sourceOrder.brandToken.id,
                    "fulfillmentRequestToken" to fulfillmentRequestTokenStringFromWebhook,
                ),
            )
            return JobRun.skip("SHIPMENT_TRACKING_SYNC not enabled for brand ${sourceOrder.brandToken.id}")
        }

        val shipmentsToCreate = job.event.payload.shipments.orEmpty().mapNotNull { shipbobShipment ->
            val shipbobShipmentId = shipbobShipment.id
                ?: error("Received shipbob order.shipped webhook with null shipment id")
            if (shipbobShipmentId.toString() in context.linkedExternalShipmentIds) {
                return@mapNotNull null
            }

            val tracking = shipbobShipment.tracking
                ?: error("Received shipbob order.shipped webhook with null tracking for shipment $shipbobShipmentId")
            val trackingNumber = tracking.trackingNumber
                ?: error("Received shipbob order.shipped webhook with null tracking number for shipment $shipbobShipmentId")
            val carrier = tracking.carrier
                ?: error("Received shipbob order.shipped webhook with null carrier for shipment $shipbobShipmentId")

            val allProducts = shipbobShipment.products
            if (allProducts.isNullOrEmpty()) {
                throw IllegalStateException("Shipment $shipbobShipmentId has no products")
            }

            val productIdentifiers = ShipbobFulfillmentShipmentMapper.toProductIdentifiers(allProducts)
            if (productIdentifiers.isEmpty()) {
                logger.warn(
                    "Skipping shipment with no linkable products",
                    mapOf(
                        "shipmentId" to shipbobShipmentId.toString(),
                        "totalProducts" to allProducts.size.toString(),
                    ),
                )
                return@mapNotNull null
            }

            val shipmentCost = job.shipmentCosts?.get(shipbobShipmentId)
                ?: shipbobShipmentCostFetcher.fetchShipmentCostOrNull(shipbobShipmentId.toLong())
                ?: throw IllegalStateException(
                    "No shipping transaction found for shipment $shipbobShipmentId",
                )

            ShippedFulfillmentShipment(
                externalShipmentId = shipbobShipmentId.toString(),
                trackingNumber = trackingNumber,
                carrier = carrier,
                fulfillmentPrice = ShipbobShipmentCostCalculator.billedAmount(
                    cost = shipmentCost,
                    sourceOrder = sourceOrder,
                    estimateResidentialSurcharge = context.estimateResidentialSurcharge,
                    carrier = carrier,
                    carrierService = tracking.carrierService,
                ),
                shippedFulfillmentProductIdentifiers = productIdentifiers,
            )
        }

        if (shipmentsToCreate.isEmpty()) {
            return JobRun.skip("No new ShipBob shipments to create for $fulfillmentRequestTokenStringFromWebhook")
        }

        return jobLocker.getLockAndDoWork(
            lockName = ShipbobFulfillmentShipmentCreateLock.lockName(fulfillmentRequestToken),
            handleNotAcquired = {
                JobRun.tryLater(
                    message = "ShipBob shipment create lock held for ${fulfillmentRequestToken.id}",
                )
            },
        ) {
            when (
                val result = shipbobFulfillmentShipmentCreator.createRemainingShipments(
                    fulfillmentRequestToken = fulfillmentRequestToken,
                    fulfillmentOrderToken = fulfillmentOrderToken,
                    shipmentsToCreate = shipmentsToCreate,
                )
            ) {
                is CreateResult.Created -> JobRun.done()
                is CreateResult.Skipped -> JobRun.skip(result.reason)
            }
        }
    }
}
