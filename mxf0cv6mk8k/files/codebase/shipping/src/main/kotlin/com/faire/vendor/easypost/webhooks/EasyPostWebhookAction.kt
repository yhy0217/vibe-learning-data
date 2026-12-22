package com.faire.vendor.easypost.webhooks

import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.extractors.RawRequestBody
import com.faire.proto.data.UserRole
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.shipments.ShippingSecretConfigKey
import com.faire.shipping.persistence.ShipmentOwnerRouter
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestContentType
import misk.web.RequestHeaders
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import okhttp3.Headers

private const val TRACKER_SIGNATURE_HEADER = "X-Hmac-Signature"

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class EasyPostWebhookAction @Inject constructor(
    private val secretConfigVars: SecretConfigVars,
    private val gson: Gson,
    private val easyPostWebhookService: EasyPostWebhookService,
    private val shipmentOwnerRouter: ShipmentOwnerRouter,
) : WebAction {
    @Post("/api/v3/shipping/easy-post/tracker-event-webhook")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ALL], useRobotSession = true)
    @Suppress("EndpointShouldReturnMessage", "EndpointBodyShouldExtendMessage")
    @DoNotLogRequest
    fun handleTrackerEvent(
        @RequestHeaders headers: Headers,
        @RawRequestBody body: String,
    ): Boolean {
        val signature = headers[TRACKER_SIGNATURE_HEADER]
        val webhookSecret = secretConfigVars.getSecretOrThrow(ShippingSecretConfigKey.EASY_POST_TRACKER_WEBHOOK_SECRET)
            .unsafelyDecode()

        if (
            !EasyPostTrackerWebhookValidator.isValidSignature(
                body = body,
                signature = signature,
                webhookSecret = webhookSecret,
            )
        ) {
            logger.warn("Failed to validate EasyPost signature. signature: $signature, body: $body")
            return false
        }

        val event = EasyPostTrackerWebhookValidator.getTrackerEvent(
            body = body,
            gson = gson,
        ) ?: return true

        logger.info(
            "Received EasyPost tracker webhook",
            mapOf(
                "tracker_id" to event.result?.id.orEmpty(),
                "shipment_id" to event.result?.shipment_id.orEmpty(),
                "status" to (event.result?.status?.name ?: ""),
            ),
        )

        val easyPostShipmentId = event.result?.shipment_id
        if (!easyPostShipmentId.isNullOrEmpty()) {
            shipmentOwnerRouter.routeByEasyPostShipmentOwner(easyPostShipmentId)
        }

        return easyPostWebhookService.handleTrackerEvent(event)
    }
}
