package com.faire.vendor.easypost.webhooks

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.google.gson.Gson
import org.assertj.core.api.Assertions.assertThat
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
private val NON_TRACKER_EVENT_BODY =
    """
  {
    "id": "evt_...",
    "object": "Event",
    "status": "pending",
    "mode": "test",
    "description": "batch.created",
    "result": {
      "id": "batch_...",
      "object": "Batch",
      "mode": "test",
      "status": {
        "created": 0,
        "queued_for_purchase": 0,
        "creation_failed": 0,
        "postage_purchased": 0,
        "postage_purchase_failed": 0
      }
    }
  }
    """.trimIndent()

@TagProductArea(ProductArea.SHIPPING)
internal class EasyPostTrackerWebhookValidatorTest {
    private val gson = Gson()

    @Test
    fun `isValidSignature returns true for a matching signature`() {
        assertThat(
            EasyPostTrackerWebhookValidator.isValidSignature(
                body = KNOWN_GOOD_BODY,
                signature = KNOWN_GOOD_SIGNATURE,
                webhookSecret = SECRET,
            ),
        ).isTrue()
    }

    @Test
    fun `isValidSignature returns false for a null signature`() {
        assertThat(
            EasyPostTrackerWebhookValidator.isValidSignature(
                body = KNOWN_GOOD_BODY,
                signature = null,
                webhookSecret = SECRET,
            ),
        ).isFalse()
    }

    @Test
    fun `isValidSignature returns false for a non-matching signature`() {
        assertThat(
            EasyPostTrackerWebhookValidator.isValidSignature(
                body = KNOWN_GOOD_BODY,
                signature = "this-signature-does-not-match-the-body",
                webhookSecret = SECRET,
            ),
        ).isFalse()
    }

    @Test
    fun `getTrackerEvent returns tracker event for tracker webhook payload`() {
        val event = EasyPostTrackerWebhookValidator.getTrackerEvent(
            body = KNOWN_GOOD_BODY,
            gson = gson,
        )!!

        assertThat(event.description).isEqualTo("tracker.created")
        assertThat(event.result?.tracking_code).isEqualTo("390633522069")
    }

    @Test
    fun `getTrackerEvent returns null for non-tracker payload`() {
        assertThat(
            EasyPostTrackerWebhookValidator.getTrackerEvent(
                body = NON_TRACKER_EVENT_BODY,
                gson = gson,
            ),
        ).isNull()
    }
}
