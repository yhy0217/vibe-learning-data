package com.faire.shipping.fulfillment.endpoint.shipbob

import com.faire.api.ApiException.Companion.badRequest
import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.toTokenOrNull
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.extractors.RawRequestBody
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.data.UserRole
import com.faire.settings.FulfillmentSetting.ENABLE_SHIPBOB_WEBHOOK_SAVES_BOXES_FOR_BATCHES_261202
import com.faire.settings.FulfillmentSetting.ENABLE_SHIPBOB_WEBHOOK_SAVES_BOXES_FOR_BRANDS_261202
import com.faire.settings.Settings
import com.faire.shipping.fulfillment.jobs.ShipbobOrderShippedEventJob
import com.faire.shipping.fulfillment.jobs.ShipbobOrderShippedPayload
import com.faire.shipping.fulfillment.jobs.ShipbobOrderShippedPayloadShipment
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentEventJob
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentPayload
import com.faire.shipping.fulfillment.jobs.ShipbobShippedEvent
import com.faire.shipping.fulfillment.jobs.ShipbobWebhookTopic
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentRequestQueries
import com.faire.shipping.fulfillment.service.shipbob.ShipbobChannelResolver
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentCostFetcher
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentCreationContextLoader
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShippedWebhookBoxSaver
import com.faire.shipping.fulfillment.service.shipbob.ShipbobSourceOrder
import com.faire.shipping.fulfillment.service.shipbob.ShipbobWebhookSignatureValidator
import com.faire.vendor.shipbob.ForShipbob
import com.google.gson.Gson
import com.google.gson.JsonObject
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestContentType
import misk.web.RequestHeaders
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import okhttp3.Headers

private val logger = Logger.getLogger(ProductArea.SHIPBOB)

/**
 * API endpoint for receiving webhooks from ShipBob.
 *
 * ShipBob sends webhook events to notify about shipment status changes.
 * The webhook topic is specified in the "x-webhook-topic" header.
 * Events are parsed and published as typed jobs for asynchronous processing.
 */
@Singleton
@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobWebhookApi @Inject constructor(
    private val jobPublisher: JobPublisher,
    @ForShipbob private val gson: Gson,
    private val signatureValidator: ShipbobWebhookSignatureValidator,
    private val shipbobShipmentCostFetcher: ShipbobShipmentCostFetcher,
    private val shipbobShippedWebhookBoxSaver: ShipbobShippedWebhookBoxSaver,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val shipbobShipmentCreationContextLoader: ShipbobShipmentCreationContextLoader,
    private val settings: Settings,
) : WebAction {

    /**
     * Handles incoming webhook events from ShipBob by parsing and publishing them as typed jobs.
     *
     * @param headers Request headers containing topic and signature
     * @param body The raw JSON payload of the webhook event
     * @return true if the webhook was successfully processed and job published
     * @throws BadRequestException if the webhook topic header is missing, unknown, or the body cannot be parsed
     * @throws UnauthorizedException if the webhook signature is invalid
     */
    @Post("/api/shipbob/webhook")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ALL], useRobotSession = true)
    @Suppress("EndpointShouldReturnMessage", "EndpointBodyShouldExtendMessage")
    @DoNotLogRequest
    fun handleWebhook(
        @RequestHeaders headers: Headers,
        @RawRequestBody body: String,
    ): Boolean {
        // Validate webhook signature
        val headersMap = headers.toMultimap().mapValues { it.value.firstOrNull() ?: "" }
        signatureValidator.validateSignature(headersMap, body)

        // Parse JSON after validation
        val jsonBody = gson.fromJson(body, JsonObject::class.java)
        val topicString = headers.get("x-webhook-topic")
            ?: throw badRequest("Missing required header: x-webhook-topic")

        val topic = ShipbobWebhookTopic.fromString(topicString)
            ?: throw badRequest("Unknown webhook topic: $topicString")

        logger.info(
            "Received ShipBob webhook",
            mapOf(
                "topic" to topicString,
                "id" to (jsonBody.get("id")?.takeIf { !it.isJsonNull }?.asString ?: "unknown"),
                "referenceId" to (jsonBody.get("reference_id")?.takeIf { !it.isJsonNull }?.asString ?: "unknown"),
            ),
        )

        when (topic) {
            ShipbobWebhookTopic.SHIPPED -> {
                val payload = parseOrderShippedPayload(jsonBody)
                val fulfillmentRequestToken = payload.referenceId?.toTokenOrNull<FULFILLMENT_REQUEST>()
                // If the reference id is a bo_ token, it is a legacy integration order
                if (payload.referenceId?.startsWith("bo_") == true) {
                    logger.warn(
                        "Skipping legacy integration order, will be handled by legacy flow",
                        mapOf(
                            "referenceId" to payload.referenceId,
                        ),
                    )
                } else if (fulfillmentRequestToken == null) {
                    logSkippedOrderWithoutFulfillmentRequestReference(payload)
                } else {
                    if (payload.shipments.isNullOrEmpty()) {
                        throw badRequest("order.shipped webhook has no shipments")
                    }
                    if (savesBoxesFromWebhook(fulfillmentRequestToken)) {
                        shipbobShippedWebhookBoxSaver.save(fulfillmentRequestToken, payload)
                    } else {
                        publishShippedEventWithBilling(payload)
                    }
                }
            }
            ShipbobWebhookTopic.SHIPMENT_DELIVERED,
            ShipbobWebhookTopic.SHIPMENT_CANCELED,
            ShipbobWebhookTopic.SHIPMENT_EXCEPTION,
            ShipbobWebhookTopic.SHIPMENT_ON_HOLD,
            -> {
                val payload = parseShipmentPayload(jsonBody)
                if (payload.referenceId?.startsWith("bo_") == true) {
                    logger.warn(
                        "Skipping legacy integration order, will be handled by legacy flow",
                        mapOf(
                            "referenceId" to payload.referenceId,
                        ),
                    )
                } else {
                    if (payload.id == null) {
                        throw badRequest("${topic.value} webhook missing required field: id")
                    }
                    jobPublisher.publish(
                        ShipbobShipmentEventJob(
                            topic = topic,
                            payload = payload,
                        ),
                    )
                }
            }
        }

        return true
    }

    private fun savesBoxesFromWebhook(fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>): Boolean {
        val fulfillmentRequestExists = transactor.callPrimaryReadOnly { session ->
            FulfillmentRequestQueries.findByTokenOrNull(session, fulfillmentRequestToken) != null
        }
        if (!fulfillmentRequestExists) {
            return false
        }
        val sourceOrder = shipbobShipmentCreationContextLoader.loadSourceOrder(fulfillmentRequestToken)
        return when (sourceOrder) {
            is ShipbobSourceOrder.BrandOrder ->
                settings.get(sourceOrder.brandToken, ENABLE_SHIPBOB_WEBHOOK_SAVES_BOXES_FOR_BRANDS_261202)
            ShipbobSourceOrder.BatchedOrder -> settings.get(ENABLE_SHIPBOB_WEBHOOK_SAVES_BOXES_FOR_BATCHES_261202)
        }
    }

    private fun logSkippedOrderWithoutFulfillmentRequestReference(payload: ShipbobOrderShippedPayload) {
        val channelName = payload.channel?.name
        val metadata = mapOf(
            "referenceId" to payload.referenceId.toString(),
            "shipbobOrderId" to payload.id.toString(),
            "channelName" to channelName.toString(),
        )
        if (channelName.equals(ShipbobChannelResolver.FAIRE_CHANNEL_NAME, ignoreCase = true)) {
            logger.warn(
                "Skipping ShipBob order.shipped webhook from the Faire channel without a Faire reference",
                metadata,
            )
        } else {
            logger.info("Skipping ShipBob order.shipped webhook for an order not created by Faire", metadata)
        }
    }

    private fun publishShippedEventWithBilling(payload: ShipbobOrderShippedPayload) {
        val (shipmentsWithoutId, shipmentsWithId) = payload.shipments.orEmpty().partition { it.id == null }
        if (shipmentsWithoutId.isNotEmpty()) {
            logger.error(
                "Skipping shipments with null id in ShipBob order.shipped webhook",
                mapOf(
                    "shipbobOrderId" to payload.id.toString(),
                    "referenceId" to payload.referenceId.orEmpty(),
                    "count" to shipmentsWithoutId.size,
                    "skippedProductReferenceIds" to shipmentsWithoutId
                        .flatMap { it.products.orEmpty() }
                        .mapNotNull { it.referenceId }
                        .joinToString(","),
                ),
            )
        }
        val (cancelledShipments, uncancelledShipments) = shipmentsWithId.partition { it.isCancelled }
        val (exceptionShipments, shippableShipments) = uncancelledShipments.partition { it.isException }
        logSkippedShipments(
            message = "Skipping cancelled shipments in ShipBob order.shipped webhook",
            payload = payload,
            skippedShipments = cancelledShipments,
        )
        logSkippedShipments(
            message = "Skipping exception shipments in ShipBob order.shipped webhook, they may ship later",
            payload = payload,
            skippedShipments = exceptionShipments,
        )
        if (shippableShipments.isEmpty()) {
            throw badRequest("order.shipped webhook has no shipments outside Cancelled or Exception")
        }
        for (shipment in shippableShipments) {
            val trackingNumber = shipment.tracking?.trackingNumber
            val carrier = shipment.tracking?.carrier
            if (trackingNumber == null || carrier == null) {
                throw badRequest(
                    "order.shipped webhook shipment ${shipment.id} missing tracking number or carrier",
                )
            }
        }
        val shipmentIds = shippableShipments.mapNotNull { it.id }
        val shipmentCosts = shipbobShipmentCostFetcher.fetchShipmentCosts(shipmentIds)
        jobPublisher.publish(
            ShipbobOrderShippedEventJob(
                event = ShipbobShippedEvent(payload.copy(shipments = shippableShipments)),
                shipmentCosts = shipmentCosts,
            ),
        )
    }

    private fun logSkippedShipments(
        message: String,
        payload: ShipbobOrderShippedPayload,
        skippedShipments: List<ShipbobOrderShippedPayloadShipment>,
    ) {
        if (skippedShipments.isEmpty()) {
            return
        }

        logger.warn(
            message,
            mapOf(
                "shipbobOrderId" to payload.id.toString(),
                "referenceId" to payload.referenceId.orEmpty(),
                "skippedShipmentIds" to skippedShipments.joinToString(",") { it.id.toString() },
                "skippedProductReferenceIds" to skippedShipments
                    .flatMap { it.products.orEmpty() }
                    .mapNotNull { it.referenceId }
                    .joinToString(","),
            ),
        )
    }

    private fun parseOrderShippedPayload(body: JsonObject): ShipbobOrderShippedPayload {
        return try {
            gson.fromJson(body, ShipbobOrderShippedPayload::class.java)
        } catch (e: Exception) {
            logger.warn(e) { "Failed to parse ShipBob order.shipped webhook body" }
            throw badRequest("Failed to parse webhook body as order.shipped payload")
        }
    }

    private fun parseShipmentPayload(body: JsonObject): ShipbobShipmentPayload {
        return try {
            gson.fromJson(body, ShipbobShipmentPayload::class.java)
        } catch (e: Exception) {
            logger.warn(e) { "Failed to parse ShipBob shipment webhook body" }
            throw badRequest("Failed to parse webhook body as shipment payload")
        }
    }
}
