package com.faire.shipping.fulfillment.service.shipbob

import com.faire.api.ApiException.Companion.badRequest
import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.jobs.ShipbobOrderShippedPayload
import com.faire.shipping.fulfillment.jobs.ShipbobOrderShippedPayloadShipment
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentPushJob
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentRequestQueries
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentPushMetrics.WebhookBoxResult
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentPushStore.NewBox
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobShippedWebhookBoxSaver @Inject constructor(
    private val shipbobShipmentPushStore: ShipbobShipmentPushStore,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
) {

    fun save(fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>, payload: ShipbobOrderShippedPayload) {
        val fulfillmentRequestExists = transactor.callPrimaryReadOnly { session ->
            FulfillmentRequestQueries.findByTokenOrNull(session, fulfillmentRequestToken) != null
        }
        if (!fulfillmentRequestExists) {
            throw badRequest("order.shipped webhook referenceId ${fulfillmentRequestToken.id} has no fulfillment request")
        }
        val logDetails = mapOf(
            "fulfillmentRequestToken" to fulfillmentRequestToken.id,
            "shipbobOrderId" to payload.id.toString(),
        )

        val shipmentsByDropResult = payload.shipments.orEmpty().groupBy(::dropResultOrNull)
        val newBoxes = shipmentsByDropResult[null].orEmpty().mapNotNull { shipment ->
            shipment.id?.let { id ->
                NewBox(
                    externalShipmentId = id.toString(),
                    trackingCode = shipment.tracking?.trackingNumber,
                    carrier = shipment.tracking?.carrier,
                )
            }
        }
        val savedBoxes = shipbobShipmentPushStore.saveNewBoxes(fulfillmentRequestToken, newBoxes)
        val alreadyKnownCount = newBoxes.size - savedBoxes.size

        for ((result, droppedShipments) in shipmentsByDropResult) {
            if (result != null) {
                logDropped(result, droppedShipments, logDetails)
            }
        }
        ShipbobShipmentPushMetrics.recordWebhookBoxes(WebhookBoxResult.SAVED, savedBoxes.size)
        ShipbobShipmentPushMetrics.recordWebhookBoxes(WebhookBoxResult.ALREADY_KNOWN, alreadyKnownCount)
        if (savedBoxes.isEmpty()) {
            return
        }
        jobPublisher.publish(ShipbobShipmentPushJob(fulfillmentRequestToken))
        logger.info(
            "Saved ShipBob boxes from the shipped webhook",
            logDetails + mapOf(
                "externalShipmentIds" to savedBoxes.joinToString(",") { it.externalShipmentId },
                "alreadyKnownCount" to alreadyKnownCount,
            ),
        )
    }

    private fun dropResultOrNull(shipment: ShipbobOrderShippedPayloadShipment): WebhookBoxResult? = when {
        shipment.id == null -> WebhookBoxResult.DROPPED_NULL_ID
        shipment.isCancelled -> WebhookBoxResult.DROPPED_CANCELLED
        shipment.isException -> WebhookBoxResult.DROPPED_EXCEPTION
        else -> null
    }

    private fun logDropped(
        result: WebhookBoxResult,
        droppedShipments: List<ShipbobOrderShippedPayloadShipment>,
        logDetails: Map<String, String>,
    ) {
        ShipbobShipmentPushMetrics.recordWebhookBoxes(result, droppedShipments.size)
        val details = logDetails + mapOf(
            "result" to result.name,
            "count" to droppedShipments.size,
            "externalShipmentIds" to droppedShipments.mapNotNull { it.id }.joinToString(","),
            "productReferenceIds" to droppedShipments
                .flatMap { it.products.orEmpty() }
                .mapNotNull { it.referenceId }
                .joinToString(","),
        )
        if (result.alerts) {
            logger.error("Dropped ShipBob boxes from the shipped webhook", details)
        } else {
            logger.info("Dropped ShipBob boxes from the shipped webhook", details)
        }
    }
}
