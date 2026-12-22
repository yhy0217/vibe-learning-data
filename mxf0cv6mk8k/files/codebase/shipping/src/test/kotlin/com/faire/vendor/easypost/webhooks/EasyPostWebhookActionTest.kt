package com.faire.vendor.easypost.webhooks

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import com.faire.shipments.ShippingSecretConfigKey
import com.faire.shipping.persistence.ShipmentOwnerRouter
import com.google.gson.Gson
import io.mockk.every
import io.mockk.mockk
import okhttp3.Headers
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val SECRET = "A1B2C3"
private const val KNOWN_GOOD_SIGNATURE =
    "hmac-sha256-hex=4840c5bb0eb772a86c78e717ff80eae84532fc33e3f30ca627a08cdf9195984f"
private val KNOWN_GOOD_BODY =
    """
  {"description":
  "tracker.created",
  "mode":"production",
  "previous_attributes":{},
  "created_at":"2022-11-14T22:57:30.000Z",
  "pending_urls":["https://webhook.site/a95cec0c-221f-4b8e-ba1d-07c8ee771783"],
  "completed_urls":[],
  "updated_at":"2022-11-14T22:57:30.000Z",
  "id":"evt_b794631a646f11edb8747b2d0725c3ba",
  "user_id":"user_0e8825e20e1a42158984a970b62b097d",
  "status":"pending",
  "object":"Event",
  "result":{
  "id":"trk_847cbac2b9fc42538afd838604e78a61",
  "object":"Tracker",
  "mode":"production",
  "tracking_code":"390633522069",
  "status":"unknown",
  "status_detail":"unknown",
  "created_at":"2022-11-14T22:57:00Z",
  "updated_at":"2022-11-14T22:57:00Z",
  "signed_by":null,
  "weight":null,
  "est_delivery_date":null,
  "shipment_id":"shp_7a1970f3153242f49cd96cc74b1a8dc1",
  "carrier":"FedEx",
  "tracking_details":[],
  "carrier_detail":null,
  "finalized":false,
  "is_return":false,
  "public_url":"https://track.easypost.com/djE6dHJrXzg0N2NiYWMyYjlmYzQyNTM4YWZkODM4NjA0ZTc4YTYx"}}
    """.trimIndent().replace("\n", "")

@TagProductArea(ProductArea.SHIPPING)
internal class EasyPostWebhookActionTest {
    private val secretConfigVars = FakeSecretConfigVars()
    private val easyPostWebhookService = mockk<EasyPostWebhookService>()
    private val shipmentOwnerRouter = mockk<ShipmentOwnerRouter>(relaxed = true)

    private val action = EasyPostWebhookAction(
        secretConfigVars = secretConfigVars,
        gson = Gson(),
        easyPostWebhookService = easyPostWebhookService,
        shipmentOwnerRouter = shipmentOwnerRouter,
    )

    private var handleTrackerEventCalls = 0

    @BeforeEach
    fun setUp() {
        handleTrackerEventCalls = 0
        secretConfigVars.overrideSecret(ShippingSecretConfigKey.EASY_POST_TRACKER_WEBHOOK_SECRET, SECRET)
        every { easyPostWebhookService.handleTrackerEvent(any()) } answers {
            handleTrackerEventCalls++
            true
        }
    }

    @Test
    fun `should reject invalid signature`() {
        val accepted = action.handleTrackerEvent(
            headers = headersWith(signature = "hmac-sha256-hex=invalid"),
            body = KNOWN_GOOD_BODY,
        )

        assertThat(accepted).isFalse()
        assertThat(handleTrackerEventCalls).isEqualTo(0)
    }

    @Test
    fun `should publish job for a valid tracker event`() {
        val accepted = action.handleTrackerEvent(
            headers = headersWith(signature = KNOWN_GOOD_SIGNATURE),
            body = KNOWN_GOOD_BODY,
        )

        assertThat(accepted).isTrue()
        assertThat(handleTrackerEventCalls).isEqualTo(1)
    }

    private fun headersWith(signature: String?): Headers {
        val builder = Headers.Builder()
        if (signature != null) {
            builder.add("X-Hmac-Signature", signature)
        }
        return builder.build()
    }
}
