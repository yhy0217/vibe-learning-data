package com.faire.vendor.easypost.webhooks

import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.persistence.Transactor
import com.faire.shipments.ShippingSecretConfigKey
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.persistence.entities.DbShippingShipment
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okhttp3.Headers
import org.apache.commons.codec.binary.Hex
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

private const val WEBHOOK_SECRET = "A1B2C3"
private const val HMAC_ALGORITHM = "HmacSHA256"
private const val KNOWN_GOOD_EASY_POST_SHIPMENT_ID = "shp_7a1970f3153242f49cd96cc74b1a8dc1"
private val KNOWN_GOOD_BODY =
    """
    {"description":"tracker.created","mode":"production","previous_attributes":{},"created_at":"2022-11-14T22:57:30.000Z","pending_urls":["https://webhook.site/a95cec0c-221f-4b8e-ba1d-07c8ee771783"],"completed_urls":[],"updated_at":"2022-11-14T22:57:30.000Z","id":"evt_b794631a646f11edb8747b2d0725c3ba","user_id":"user_0e8825e20e1a42158984a970b62b097d","status":"pending","object":"Event","result":{"id":"trk_847cbac2b9fc42538afd838604e78a61","object":"Tracker","mode":"production","tracking_code":"390633522069","status":"unknown","status_detail":"unknown","created_at":"2022-11-14T22:57:00Z","updated_at":"2022-11-14T22:57:00Z","signed_by":null,"weight":null,"est_delivery_date":null,"shipment_id":"shp_7a1970f3153242f49cd96cc74b1a8dc1","carrier":"FedEx","tracking_details":[],"carrier_detail":null,"finalized":false,"is_return":false,"public_url":"https://track.easypost.com/djE6dHJrXzg0N2NiYWMyYjlmYzQyNTM4YWZkODM4NjA0ZTc4YTYx"}}
    """.trimIndent()

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class EasyPostWebhookActionIntegrationTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var webhookAction: EasyPostWebhookAction

    @Inject
    private lateinit var secretConfigVars: FakeSecretConfigVars

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @BeforeEach
    fun setUp() {
        secretConfigVars.overrideSecret(ShippingSecretConfigKey.EASY_POST_TRACKER_WEBHOOK_SECRET, WEBHOOK_SECRET)
    }

    @Test
    fun `valid tracker event with dark-read on returns successfully`() {
        transactor.callPrimary { session ->
            dbShipmentFactory.create(
                session,
                easyPostShipmentId = KNOWN_GOOD_EASY_POST_SHIPMENT_ID,
                brandOwnerToken = Token.generate(),
            )
        }

        val accepted = actionScopedRequestInformationProvider.enteringActionScope {
            webhookAction.handleTrackerEvent(
                headers = headersWith(signature = computeSignature(KNOWN_GOOD_BODY)),
                body = KNOWN_GOOD_BODY,
            )
        }

        assertThat(accepted).isTrue()
    }

    @Test
    fun `invalid signature is rejected`() {
        val accepted = webhookAction.handleTrackerEvent(
            headers = headersWith(signature = "hmac-sha256-hex=invalid"),
            body = KNOWN_GOOD_BODY,
        )

        assertThat(accepted).isFalse()
    }

    private fun computeSignature(body: String): String {
        val signingKey = SecretKeySpec(WEBHOOK_SECRET.toByteArray(), HMAC_ALGORITHM)
        val mac = Mac.getInstance(HMAC_ALGORITHM).apply { init(signingKey) }
        val hex = Hex.encodeHexString(mac.doFinal(body.toByteArray()))
        return "hmac-sha256-hex=$hex"
    }

    private fun headersWith(signature: String): Headers {
        return Headers.Builder().add("X-Hmac-Signature", signature).build()
    }
}
