package com.faire.shipping.fulfillment.endpoint.shipbob

import com.faire.api.isBadRequest
import com.faire.api.isUnauthorized
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.secret_config_vars.BackendSecretConfigKey
import com.faire.settings.FulfillmentSetting.ENABLE_SHIPBOB_WEBHOOK_SAVES_BOXES_FOR_BATCHES_261202
import com.faire.settings.FulfillmentSetting.ENABLE_SHIPBOB_WEBHOOK_SAVES_BOXES_FOR_BRANDS_261202
import com.faire.settings.SettingsMutator
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.backend_views.ShippingBrandOrderSeeder
import com.faire.shipping.backend_views.ShippingRetailerSeeder
import com.faire.shipping.fulfillment.jobs.ShipbobOrderShippedEventJob
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentCost
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentEventJob
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentPayload
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentPushJob
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentSurcharge
import com.faire.shipping.fulfillment.jobs.ShipbobWebhookTopic
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequest
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentShipmentQueries
import com.faire.shipping.fulfillment.service.shipbob.createShipbobShippingTransaction
import com.faire.shipping.proto.FulfillmentRequest.FulfillmentStatus
import com.faire.shipping.proto.FulfillmentRequest.PushStatus
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.ForShipbob
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okhttp3.Headers
import org.apache.commons.codec.binary.Base64
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

// This is a fake secret and token for testing purposes only
private const val TEST_SECRET = "whsec_cMutGtNXk1UcHHqk96E8zcsYTeEkMTnl"
private const val TEST_PAT_TOKEN = "eyJhbGciOiJSUzI1NiIsInR5cCI6IkpXVCJ9.test-pat-token"
private const val TEST_TIMESTAMP = 1755884852L
private const val DEFAULT_SHIPMENT_ID = 100
private const val FULFILLMENT_REQUEST_REFERENCE_ID = "freq_ref12345"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobWebhookApiTest {
    @MiskTestModule
    private val module = TestShippingCrdbAppModule()

    @Inject
    private lateinit var shipbobWebhookApi: ShipbobWebhookApi

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    @ForShipbob
    private lateinit var shipbobGson: Gson

    @Inject
    private lateinit var secretConfigVars: FakeSecretConfigVars

    @Inject
    private lateinit var shipbobServiceApi: FakeShipbobServiceApi

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var dbFulfillmentRequestFactory: DbFulfillmentRequest.Factory

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var shippingBrandOrderSeeder: ShippingBrandOrderSeeder

    @Inject
    private lateinit var shippingRetailerSeeder: ShippingRetailerSeeder

    @BeforeEach
    fun setUp() {
        jobPublisher.clearAllJobs()
        settingsMutator.writeSingleValue(ENABLE_SHIPBOB_WEBHOOK_SAVES_BOXES_FOR_BRANDS_261202, false)
        settingsMutator.writeSingleValue(ENABLE_SHIPBOB_WEBHOOK_SAVES_BOXES_FOR_BATCHES_261202, false)
        secretConfigVars.overrideSecret(
            BackendSecretConfigKey.SHIPBOB_WEBHOOK_SECRET,
            TEST_SECRET,
        )
        secretConfigVars.overrideSecret(
            BackendSecretConfigKey.SHIPBOB_PAT_TOKEN,
            TEST_PAT_TOKEN,
        )
    }

    private fun computeSignature(webhookId: String, timestamp: String, body: String): String {
        val signedPayload = "$webhookId.$timestamp.$body"
        // Extract and decode the secret (format: whsec_<base64_secret>)
        val secretBytes = if (TEST_SECRET.startsWith("whsec_")) {
            Base64.decodeBase64(TEST_SECRET.substring("whsec_".length))
        } else {
            Base64.decodeBase64(TEST_SECRET)
        }
        val secretKey = SecretKeySpec(secretBytes, "HmacSHA256")
        val mac = Mac.getInstance("HmacSHA256").apply { init(secretKey) }
        val hash = mac.doFinal(signedPayload.toByteArray(Charsets.UTF_8))
        return Base64.encodeBase64String(hash)
    }

    private fun createWebhookHeaders(topic: String, body: String): Headers {
        val webhookId = "msg_test_${UUID.randomUUID()}"
        val timestamp = TEST_TIMESTAMP.toString()
        val signature = computeSignature(webhookId, timestamp, body)

        return Headers.Builder()
            .add("x-webhook-topic", topic)
            .add("webhook-signature", "v1,$signature")
            .add("webhook-timestamp", timestamp)
            .add("webhook-id", webhookId)
            .build()
    }

    @Test
    fun `handleWebhook successfully publishes job for order shipped event`() {
        shipbobServiceApi.addTransaction(
            createShipbobShippingTransaction(shipmentId = DEFAULT_SHIPMENT_ID, amount = 10.0),
        )
        val body = """
            {
                "id": 12345,
                "order_number": "bo_b24b",
                "reference_id": "freq_nfsj4",
                "shipments": [{"id": $DEFAULT_SHIPMENT_ID, "tracking": {"carrier": "USPS", "tracking_number": "TRK001"}}]
            }
        """.trimIndent()
        val headers = createWebhookHeaders(ShipbobWebhookTopic.SHIPPED.value, body)

        val result = shipbobWebhookApi.handleWebhook(headers, body)

        assertThat(result).isTrue()
        with(jobPublisher.publishedJobs<ShipbobOrderShippedEventJob>().single()) {
            assertThat(event.payload.id).isEqualTo(12345)
            assertThat(event.payload.orderNumber).isEqualTo("bo_b24b")
            assertThat(event.payload.referenceId).isEqualTo("freq_nfsj4")
        }
        assertThat(jobPublisher.publishedJobs<ShipbobShipmentEventJob>()).isEmpty()
    }

    @Test
    fun `handleWebhook successfully publishes job for order shipment delivered event`() {
        val body = """{"id": 67890, "order_id": 11111, "reference_id": "REF-67890", "status": "Delivered"}"""
        val headers = createWebhookHeaders(ShipbobWebhookTopic.SHIPMENT_DELIVERED.value, body)

        val result = shipbobWebhookApi.handleWebhook(headers, body)

        assertThat(result).isTrue()
        with(jobPublisher.publishedJobs<ShipbobShipmentEventJob>().single()) {
            assertThat(topic).isEqualTo(ShipbobWebhookTopic.SHIPMENT_DELIVERED)
            assertThat(payload.id).isEqualTo(67890)
            assertThat(payload.orderId).isEqualTo(11111)
            assertThat(payload.referenceId).isEqualTo("REF-67890")
            assertThat(payload.status).isEqualTo("Delivered")
        }
        assertThat(jobPublisher.publishedJobs<ShipbobOrderShippedEventJob>()).isEmpty()
    }

    @Test
    fun `handleWebhook throws UnauthorizedException when webhook signature is missing`() {
        val body = """{"order_id": "12345"}"""
        val headers = Headers.Builder()
            .add("x-webhook-topic", ShipbobWebhookTopic.SHIPPED.value)
            .add("webhook-timestamp", "1755884852")
            .add("webhook-id", "msg_test123")
            .build()

        assertThatThrownBy {
            shipbobWebhookApi.handleWebhook(headers, body)
        }
            .isUnauthorized("Missing webhook signature")

        assertThat(jobPublisher.publishedJobs<ShipbobOrderShippedEventJob>()).isEmpty()
        assertThat(jobPublisher.publishedJobs<ShipbobShipmentEventJob>()).isEmpty()
    }

    @Test
    fun `handleWebhook throws UnauthorizedException when webhook signature is invalid`() {
        val body = """{"order_id": "12345"}"""
        val headers = Headers.Builder()
            .add("x-webhook-topic", ShipbobWebhookTopic.SHIPPED.value)
            .add("webhook-signature", "v1,invalidSignature")
            .add("webhook-timestamp", "1755884852")
            .add("webhook-id", "msg_test123")
            .build()

        assertThatThrownBy {
            shipbobWebhookApi.handleWebhook(headers, body)
        }
            .isUnauthorized("Invalid webhook signature")

        assertThat(jobPublisher.publishedJobs<ShipbobOrderShippedEventJob>()).isEmpty()
        assertThat(jobPublisher.publishedJobs<ShipbobShipmentEventJob>()).isEmpty()
    }

    @Test
    fun `handleWebhook throws BadRequestException when webhook topic header is missing`() {
        val body = """{"order_id": "12345"}"""
        val webhookId = "msg_test123"
        val timestamp = "1755884852"
        val signature = computeSignature(webhookId, timestamp, body)
        val headers = Headers.Builder()
            .add("webhook-signature", "v1,$signature")
            .add("webhook-timestamp", timestamp)
            .add("webhook-id", webhookId)
            .build()

        assertThatThrownBy {
            shipbobWebhookApi.handleWebhook(headers, body)
        }
            .isBadRequest("Missing required header: x-webhook-topic")

        assertThat(jobPublisher.publishedJobs<ShipbobOrderShippedEventJob>()).isEmpty()
        assertThat(jobPublisher.publishedJobs<ShipbobShipmentEventJob>()).isEmpty()
    }

    @Test
    fun `handleWebhook publishes jobs for multiple events of same type`() {
        val shipmentId1 = 1
        val shipmentId2 = 2
        shipbobServiceApi.addTransaction(
            createShipbobShippingTransaction(shipmentId = shipmentId1, amount = 10.0),
        )
        shipbobServiceApi.addTransaction(
            createShipbobShippingTransaction(shipmentId = shipmentId2, amount = 10.0),
        )
        val body1 = """{"id": 12345, "order_number": "bo_nr3h", "reference_id": "freq_multi1", "shipments": [{"id": $shipmentId1, "tracking": {"carrier": "USPS", "tracking_number": "TRK001"}}]}"""
        val body2 = """{"id": 67890, "order_number": "bo_nerf3", "reference_id": "freq_multi2", "shipments": [{"id": $shipmentId2, "tracking": {"carrier": "UPS", "tracking_number": "TRK002"}}]}"""

        val headers1 = createWebhookHeaders(ShipbobWebhookTopic.SHIPPED.value, body1)
        val headers2 = createWebhookHeaders(ShipbobWebhookTopic.SHIPPED.value, body2)

        val result1 = shipbobWebhookApi.handleWebhook(headers1, body1)
        val result2 = shipbobWebhookApi.handleWebhook(headers2, body2)

        assertThat(result1).isTrue()
        assertThat(result2).isTrue()
        with(jobPublisher.publishedJobs<ShipbobOrderShippedEventJob>()) {
            assertThat(this).hasSize(2)
            assertThat(this[0].event.payload.id).isEqualTo(12345)
            assertThat(this[1].event.payload.id).isEqualTo(67890)
        }
    }

    @Test
    fun `handleWebhook publishes jobs for different event types`() {
        shipbobServiceApi.addTransaction(
            createShipbobShippingTransaction(shipmentId = DEFAULT_SHIPMENT_ID, amount = 10.0),
        )
        val shippedBody = """{"id": 12345, "order_number": "bo_mfw3", "reference_id" : "$FULFILLMENT_REQUEST_REFERENCE_ID", "shipments": [{"id": $DEFAULT_SHIPMENT_ID, "tracking": {"carrier": "USPS", "tracking_number": "TRK001"}}]}"""
        val deliveredBody = """{"id": 67890, "order_id": 11111}"""

        val shippedHeaders = createWebhookHeaders(ShipbobWebhookTopic.SHIPPED.value, shippedBody)
        val deliveredHeaders = createWebhookHeaders(ShipbobWebhookTopic.SHIPMENT_DELIVERED.value, deliveredBody)

        val result1 = shipbobWebhookApi.handleWebhook(shippedHeaders, shippedBody)
        val result2 = shipbobWebhookApi.handleWebhook(deliveredHeaders, deliveredBody)

        assertThat(result1).isTrue()
        assertThat(result2).isTrue()
        assertThat(jobPublisher.publishedJobs<ShipbobOrderShippedEventJob>()).hasSize(1)
        assertThat(jobPublisher.publishedJobs<ShipbobShipmentEventJob>()).hasSize(1)

        with(jobPublisher.publishedJobs<ShipbobOrderShippedEventJob>().single()) {
            assertThat(event.payload.id).isEqualTo(12345)
        }
        with(jobPublisher.publishedJobs<ShipbobShipmentEventJob>().single()) {
            assertThat(topic).isEqualTo(ShipbobWebhookTopic.SHIPMENT_DELIVERED)
            assertThat(payload.id).isEqualTo(67890)
        }
    }

    @Test
    fun `handleWebhook throws BadRequestException for unknown webhook topic`() {
        val body = """{"order_id": "12345"}"""
        val headers = createWebhookHeaders("unknown.topic", body)

        assertThatThrownBy {
            shipbobWebhookApi.handleWebhook(headers, body)
        }
            .isBadRequest("Unknown webhook topic: unknown.topic")

        assertThat(jobPublisher.publishedJobs<ShipbobOrderShippedEventJob>()).isEmpty()
        assertThat(jobPublisher.publishedJobs<ShipbobShipmentEventJob>()).isEmpty()
    }

    @Test
    fun `handleWebhook successfully publishes job for order shipment canceled event`() {
        val body = """{"id": 11111, "order_id": 22222, "reference_id": "REF-11111", "status": "Canceled"}"""
        val headers = createWebhookHeaders(ShipbobWebhookTopic.SHIPMENT_CANCELED.value, body)

        val result = shipbobWebhookApi.handleWebhook(headers, body)

        assertThat(result).isTrue()
        with(jobPublisher.publishedJobs<ShipbobShipmentEventJob>().single()) {
            assertThat(topic).isEqualTo(ShipbobWebhookTopic.SHIPMENT_CANCELED)
            assertThat(payload.id).isEqualTo(11111)
            assertThat(payload.orderId).isEqualTo(22222)
            assertThat(payload.status).isEqualTo("Canceled")
        }
    }

    @Test
    fun `handleWebhook successfully publishes job for order shipment exception event`() {
        val body = """{"id": 22222, "order_id": 33333, "reference_id": "REF-22222", "status": "Exception"}"""
        val headers = createWebhookHeaders(ShipbobWebhookTopic.SHIPMENT_EXCEPTION.value, body)

        val result = shipbobWebhookApi.handleWebhook(headers, body)

        assertThat(result).isTrue()
        with(jobPublisher.publishedJobs<ShipbobShipmentEventJob>().single()) {
            assertThat(topic).isEqualTo(ShipbobWebhookTopic.SHIPMENT_EXCEPTION)
            assertThat(payload.id).isEqualTo(22222)
            assertThat(payload.orderId).isEqualTo(33333)
            assertThat(payload.status).isEqualTo("Exception")
        }
    }

    @Test
    fun `handleWebhook successfully publishes job for order shipment on hold event`() {
        val body = """{"id": 33333, "order_id": 44444, "reference_id": "REF-33333", "status": "OnHold"}"""
        val headers = createWebhookHeaders(ShipbobWebhookTopic.SHIPMENT_ON_HOLD.value, body)

        val result = shipbobWebhookApi.handleWebhook(headers, body)

        assertThat(result).isTrue()
        with(jobPublisher.publishedJobs<ShipbobShipmentEventJob>().single()) {
            assertThat(topic).isEqualTo(ShipbobWebhookTopic.SHIPMENT_ON_HOLD)
            assertThat(payload.id).isEqualTo(33333)
            assertThat(payload.orderId).isEqualTo(44444)
            assertThat(payload.status).isEqualTo("OnHold")
        }
    }

    @Test
    fun `handleWebhook successfully parses shipment payload with tracking object`() {
        val body = """{
            "id": 67890,
            "order_id": 11111,
            "reference_id": "REF-67890",
            "status": "Delivered",
            "delivery_date": "2026-03-06T17:38:39Z",
            "tracking": {
                "carrier": "FedEx",
                "carrier_service": "FedEx Ground",
                "tracking_number": "399375951510",
                "tracking_url": "https://www.fedex.com/track?tracknumbers=399375951510",
                "bol": null,
                "pro_number": null,
                "scac": null,
                "shipping_date": "2026-03-06T12:36:00Z"
            }
        }
        """.trimIndent()
        val headers = createWebhookHeaders(ShipbobWebhookTopic.SHIPMENT_DELIVERED.value, body)

        // Previously this threw "Expected STRING but was BEGIN_OBJECT at path $.tracking"
        val result = shipbobWebhookApi.handleWebhook(headers, body)

        assertThat(result).isTrue()
        assertThat(jobPublisher.publishedJobs<ShipbobShipmentEventJob>()).hasSize(1)

        // Parse directly with @ForShipbob Gson to verify tracking fields using the same
        // Gson instance and snake_case JSON as the production webhook handler.
        val parsed = shipbobGson.fromJson(body, ShipbobShipmentPayload::class.java)
        assertThat(parsed.id).isEqualTo(67890)
        assertThat(parsed.orderId).isEqualTo(11111)
        assertThat(parsed.referenceId).isEqualTo("REF-67890")
        assertThat(parsed.status).isEqualTo("Delivered")
        assertThat(parsed.tracking).isNotNull()
        assertThat(parsed.tracking?.carrier).isEqualTo("FedEx")
        assertThat(parsed.tracking?.carrierService).isEqualTo("FedEx Ground")
        assertThat(parsed.tracking?.trackingNumber).isEqualTo("399375951510")
    }

    @Test
    fun `handleWebhook skips publishing job for order shipped event with null referenceId`() {
        val body = """
            {
                "id": 12345,
                "order_number": "ORD-12345",
                "shipments": [{"id": $DEFAULT_SHIPMENT_ID, "tracking": {"carrier": "USPS", "tracking_number": "TRK001"}}]
            }
        """.trimIndent()
        val headers = createWebhookHeaders(ShipbobWebhookTopic.SHIPPED.value, body)

        val result = shipbobWebhookApi.handleWebhook(headers, body)

        assertThat(result).isTrue()
        assertThat(jobPublisher.publishedJobs<ShipbobOrderShippedEventJob>()).isEmpty()
        assertThat(shipbobServiceApi.getSearchTransactionsCalls()).isEmpty()
    }

    @Test
    fun `handleWebhook skips shipments with null id and publishes the remaining shipments`() {
        shipbobServiceApi.addTransaction(
            createShipbobShippingTransaction(shipmentId = DEFAULT_SHIPMENT_ID, amount = 10.0),
        )
        val body = """
            {
                "id": 12345,
                "reference_id": "$FULFILLMENT_REQUEST_REFERENCE_ID",
                "shipments": [
                    {"tracking": {"tracking_number": "TRK123", "carrier": "FedEx"}},
                    {"id": $DEFAULT_SHIPMENT_ID, "tracking": {"tracking_number": "TRK001", "carrier": "USPS"}}
                ]
            }
        """.trimIndent()
        val headers = createWebhookHeaders(ShipbobWebhookTopic.SHIPPED.value, body)

        val result = shipbobWebhookApi.handleWebhook(headers, body)

        assertThat(result).isTrue()
        with(jobPublisher.publishedJobs<ShipbobOrderShippedEventJob>().single()) {
            assertThat(event.payload.shipments.orEmpty().map { it.id }).containsExactly(DEFAULT_SHIPMENT_ID)
            assertThat(shipmentCosts).containsOnlyKeys(DEFAULT_SHIPMENT_ID)
        }
        assertThat(TestErrorAppender.takeLastMessage())
            .isEqualTo("Skipping shipments with null id in ShipBob order.shipped webhook")
    }

    @Test
    fun `handleWebhook throws BadRequestException for order shipped event with shipment missing tracking`() {
        val body = """{"id": 12345, "reference_id": "$FULFILLMENT_REQUEST_REFERENCE_ID", "shipments": [{"id": 99, "tracking": {"carrier": "FedEx"}}]}"""
        val headers = createWebhookHeaders(ShipbobWebhookTopic.SHIPPED.value, body)

        assertThatThrownBy {
            shipbobWebhookApi.handleWebhook(headers, body)
        }
            .isBadRequest("order.shipped webhook shipment 99 missing tracking number or carrier")

        assertThat(jobPublisher.publishedJobs<ShipbobOrderShippedEventJob>()).isEmpty()
    }

    @Test
    fun `handleWebhook throws BadRequestException for order shipped event with shipment missing carrier`() {
        val body = """{"id": 12345, "reference_id": "$FULFILLMENT_REQUEST_REFERENCE_ID", "shipments": [{"id": 99, "tracking": {"tracking_number": "TRK123"}}]}"""
        val headers = createWebhookHeaders(ShipbobWebhookTopic.SHIPPED.value, body)

        assertThatThrownBy {
            shipbobWebhookApi.handleWebhook(headers, body)
        }
            .isBadRequest("order.shipped webhook shipment 99 missing tracking number or carrier")

        assertThat(jobPublisher.publishedJobs<ShipbobOrderShippedEventJob>()).isEmpty()
    }

    @Test
    fun `handleWebhook throws BadRequestException for shipment delivered event with null id`() {
        val body = """{"order_id": 11111, "reference_id": "REF-67890", "status": "Delivered"}"""
        val headers = createWebhookHeaders(ShipbobWebhookTopic.SHIPMENT_DELIVERED.value, body)

        assertThatThrownBy {
            shipbobWebhookApi.handleWebhook(headers, body)
        }
            .isBadRequest("${ShipbobWebhookTopic.SHIPMENT_DELIVERED.value} webhook missing required field: id")

        assertThat(jobPublisher.publishedJobs<ShipbobShipmentEventJob>()).isEmpty()
    }

    @Test
    fun `handleWebhook throws BadRequestException for shipment canceled event with null id`() {
        val body = """{"order_id": 22222, "reference_id": "REF-11111", "status": "Canceled"}"""
        val headers = createWebhookHeaders(ShipbobWebhookTopic.SHIPMENT_CANCELED.value, body)

        assertThatThrownBy {
            shipbobWebhookApi.handleWebhook(headers, body)
        }
            .isBadRequest("${ShipbobWebhookTopic.SHIPMENT_CANCELED.value} webhook missing required field: id")

        assertThat(jobPublisher.publishedJobs<ShipbobShipmentEventJob>()).isEmpty()
    }

    @Test
    fun `handleWebhook throws BadRequestException for shipment on hold event with null id`() {
        val body = """{"order_id": 33333, "reference_id": "REF-33333", "status": "OnHold"}"""
        val headers = createWebhookHeaders(ShipbobWebhookTopic.SHIPMENT_ON_HOLD.value, body)

        assertThatThrownBy {
            shipbobWebhookApi.handleWebhook(headers, body)
        }
            .isBadRequest("${ShipbobWebhookTopic.SHIPMENT_ON_HOLD.value} webhook missing required field: id")

        assertThat(jobPublisher.publishedJobs<ShipbobShipmentEventJob>()).isEmpty()
    }

    @Test
    fun `handleWebhook throws BadRequestException for shipment exception event with null id`() {
        val body = """{"order_id": 44444, "reference_id": "REF-44444", "status": "Exception"}"""
        val headers = createWebhookHeaders(ShipbobWebhookTopic.SHIPMENT_EXCEPTION.value, body)

        assertThatThrownBy {
            shipbobWebhookApi.handleWebhook(headers, body)
        }
            .isBadRequest("${ShipbobWebhookTopic.SHIPMENT_EXCEPTION.value} webhook missing required field: id")

        assertThat(jobPublisher.publishedJobs<ShipbobShipmentEventJob>()).isEmpty()
    }

    @Test
    fun `handleWebhook successfully publishes job for order shipped event with valid shipments`() {
        shipbobServiceApi.addTransaction(
            createShipbobShippingTransaction(shipmentId = 99, amount = 10.0),
        )
        val body = """{
            "id": 12345,
            "reference_id": "$FULFILLMENT_REQUEST_REFERENCE_ID",
            "shipments": [
                {
                    "id": 99,
                    "tracking": {
                        "tracking_number": "TRK123",
                        "carrier": "FedEx"
                    }
                }
            ]
        }"""
        val headers = createWebhookHeaders(ShipbobWebhookTopic.SHIPPED.value, body)

        val result = shipbobWebhookApi.handleWebhook(headers, body)

        assertThat(result).isTrue()
        assertThat(jobPublisher.publishedJobs<ShipbobOrderShippedEventJob>()).hasSize(1)
    }

    @Test
    fun `handleWebhook skips cancelled and exception shipments and publishes the remaining shipments`() {
        val shippedShipmentId = 101
        val cancelledShipmentId = 102
        val exceptionShipmentId = 104
        shipbobServiceApi.addTransaction(
            createShipbobShippingTransaction(shipmentId = shippedShipmentId, amount = 10.0),
        )
        val body = """
            {
                "id": 12345,
                "order_number": "bo_cnx1",
                "reference_id": "freq_cancelled",
                "status": "PartiallyFulfilled",
                "shipments": [
                    {
                        "id": $shippedShipmentId,
                        "status": "Completed",
                        "tracking": {"carrier": "FedEx", "tracking_number": "TRK001"}
                    },
                    {
                        "id": $cancelledShipmentId,
                        "status": "Cancelled",
                        "products": [{"id": 1, "reference_id": "po_cancelled"}],
                        "tracking": null
                    },
                    {
                        "id": $exceptionShipmentId,
                        "status": "Exception",
                        "products": [{"id": 2, "reference_id": "po_exception"}],
                        "tracking": null
                    }
                ]
            }
        """.trimIndent()
        val headers = createWebhookHeaders(ShipbobWebhookTopic.SHIPPED.value, body)

        val result = shipbobWebhookApi.handleWebhook(headers, body)

        assertThat(result).isTrue()
        with(jobPublisher.publishedJobs<ShipbobOrderShippedEventJob>().single()) {
            assertThat(event.payload.shipments.orEmpty().map { it.id }).containsExactly(shippedShipmentId)
            assertThat(shipmentCosts).containsOnlyKeys(shippedShipmentId)
        }
    }

    @Test
    fun `handleWebhook throws BadRequestException when all order shipped shipments are cancelled or in exception`() {
        val body = """
            {
                "id": 12345,
                "order_number": "bo_cnx2",
                "reference_id": "freq_all_cancelled",
                "shipments": [
                    {"id": 103, "status": "Cancelled", "tracking": null},
                    {"id": 105, "status": "Exception", "tracking": null}
                ]
            }
        """.trimIndent()
        val headers = createWebhookHeaders(ShipbobWebhookTopic.SHIPPED.value, body)

        assertThatThrownBy {
            shipbobWebhookApi.handleWebhook(headers, body)
        }.isBadRequest("order.shipped webhook has no shipments outside Cancelled or Exception")

        assertThat(jobPublisher.publishedJobs<ShipbobOrderShippedEventJob>()).isEmpty()
    }

    @Test
    fun `handleWebhook skips publishing job for order shipped event with legacy integration order (bo_ prefix)`() {
        val body = """{"id": 64677, "order_number": "ORD-64677", "reference_id": "bo_legacy_123"}"""
        val headers = createWebhookHeaders(ShipbobWebhookTopic.SHIPPED.value, body)
        val result = shipbobWebhookApi.handleWebhook(headers, body)

        assertThat(result).isTrue()
        assertThat(jobPublisher.publishedJobs<ShipbobOrderShippedEventJob>()).isEmpty()
        assertThat(jobPublisher.publishedJobs<ShipbobShipmentEventJob>()).isEmpty()
    }

    @ParameterizedTest
    @ValueSource(strings = ["11241476292902", "SWB_Return_20261112"])
    fun `handleWebhook skips publishing job for order shipped event for an order not created by Faire`(
        referenceId: String,
    ) {
        val body = """
            {
                "id": 12345,
                "reference_id": "$referenceId",
                "shipments": [{"id": $DEFAULT_SHIPMENT_ID, "tracking": {"carrier": "USPS", "tracking_number": "TRK001"}}]
            }
        """.trimIndent()
        val headers = createWebhookHeaders(ShipbobWebhookTopic.SHIPPED.value, body)

        val result = shipbobWebhookApi.handleWebhook(headers, body)

        assertThat(result).isTrue()
        assertThat(jobPublisher.publishedJobs<ShipbobOrderShippedEventJob>()).isEmpty()
        assertThat(shipbobServiceApi.getSearchTransactionsCalls()).isEmpty()
    }

    @Test
    fun `handleWebhook skips publishing job for order shipped event from the Faire channel without a Faire reference`() {
        val body = """
            {
                "id": 12345,
                "reference_id": "11241476292902",
                "channel": {"id": 1, "name": "Faire"},
                "shipments": [{"id": $DEFAULT_SHIPMENT_ID, "tracking": {"carrier": "USPS", "tracking_number": "TRK001"}}]
            }
        """.trimIndent()
        val headers = createWebhookHeaders(ShipbobWebhookTopic.SHIPPED.value, body)

        val result = shipbobWebhookApi.handleWebhook(headers, body)

        assertThat(result).isTrue()
        assertThat(jobPublisher.publishedJobs<ShipbobOrderShippedEventJob>()).isEmpty()
        assertThat(shipbobServiceApi.getSearchTransactionsCalls()).isEmpty()
    }

    @Test
    fun `handleWebhook skips publishing job for order delivered event with legacy integration order (bo_ prefix)`() {
        val body = """{"id": 12355, "order_id": 09573, "reference_id": "bo_legacy_shipment_643", "status": "Delivered"}"""
        val headers = createWebhookHeaders(ShipbobWebhookTopic.SHIPMENT_DELIVERED.value, body)
        val result = shipbobWebhookApi.handleWebhook(headers, body)

        assertThat(result).isTrue()
        assertThat(jobPublisher.publishedJobs<ShipbobOrderShippedEventJob>()).isEmpty()
        assertThat(jobPublisher.publishedJobs<ShipbobShipmentEventJob>()).isEmpty()
    }

    @Test
    fun `handleWebhook skips publishing job for order canceled event with legacy integration order (bo_ prefix)`() {
        val body = """{"id": 93853, "order_id": 09356, "reference_id": "bo_legacy_canceled_86", "status": "Canceled"}"""
        val headers = createWebhookHeaders(ShipbobWebhookTopic.SHIPMENT_CANCELED.value, body)

        val result = shipbobWebhookApi.handleWebhook(headers, body)

        assertThat(result).isTrue()
        assertThat(jobPublisher.publishedJobs<ShipbobOrderShippedEventJob>()).isEmpty()
        assertThat(jobPublisher.publishedJobs<ShipbobShipmentEventJob>()).isEmpty()
    }

    @Test
    fun `handleWebhook publishes job with pre-fetched shipment costs when billing data is available`() {
        val shipmentId = 42
        shipbobServiceApi.addTransaction(
            createShipbobShippingTransaction(shipmentId = shipmentId, amount = 12.50, currencyCode = "USD"),
        )

        val body = """
            {
                "id": 12345,
                "order_number": "bo_nfw3",
                "reference_id": "freq_test123",
                "shipments": [
                    {
                        "id": $shipmentId,
                        "tracking": {
                            "carrier": "USPS",
                            "tracking_number": "9400100000000000000001"
                        }
                    }
                ]
            }
        """.trimIndent()
        val headers = createWebhookHeaders(ShipbobWebhookTopic.SHIPPED.value, body)

        val result = shipbobWebhookApi.handleWebhook(headers, body)

        assertThat(result).isTrue()
        with(jobPublisher.publishedJobs<ShipbobOrderShippedEventJob>().single()) {
            assertThat(event.payload.id).isEqualTo(12345)
            assertThat(shipmentCosts).hasSize(1)
            assertThat(shipmentCosts).containsEntry(shipmentId, shipmentCost(12.50))
        }
    }

    @Test
    fun `handleWebhook publishes shipping and surcharge amounts separately`() {
        val shipmentId = 42
        shipbobServiceApi.addTransaction(
            createShipbobShippingTransaction(shipmentId = shipmentId, amount = 12.50, currencyCode = "USD"),
        )
        shipbobServiceApi.addTransaction(
            createShipbobShippingTransaction(
                shipmentId = shipmentId,
                amount = 0.80,
                currencyCode = "USD",
                transactionId = "fuel_$shipmentId",
                transactionFee = "Outsourced Fuel Surcharge",
            ),
        )

        val body = """
            {
                "id": 12345,
                "order_number": "bo_nfw3",
                "reference_id": "freq_test123",
                "shipments": [
                    {
                        "id": $shipmentId,
                        "tracking": {
                            "carrier": "USPS",
                            "tracking_number": "9400100000000000000001"
                        }
                    }
                ]
            }
        """.trimIndent()
        val headers = createWebhookHeaders(ShipbobWebhookTopic.SHIPPED.value, body)

        val result = shipbobWebhookApi.handleWebhook(headers, body)

        assertThat(result).isTrue()
        assertThat(jobPublisher.publishedJobs<ShipbobOrderShippedEventJob>().single().shipmentCosts)
            .containsEntry(
                shipmentId,
                shipmentCost(
                    amount = 12.50,
                    surcharges = listOf(ShipbobShipmentSurcharge(amount = 0.80, currencyCode = "USD")),
                ),
            )
    }

    @Test
    fun `handleWebhook publishes job with costs for multiple shipments`() {
        val shipmentId1 = 10
        val shipmentId2 = 20
        shipbobServiceApi.addTransaction(
            createShipbobShippingTransaction(shipmentId = shipmentId1, amount = 5.0),
        )
        shipbobServiceApi.addTransaction(
            createShipbobShippingTransaction(shipmentId = shipmentId2, amount = 8.75),
        )

        val body = """
            {
                "id": 12345,
                "order_number": "bo_mnwfw5",
                "reference_id": "freq_multi",
                "shipments": [
                    {"id": $shipmentId1, "tracking": {"carrier": "USPS", "tracking_number": "111"}},
                    {"id": $shipmentId2, "tracking": {"carrier": "UPS", "tracking_number": "222"}}
                ]
            }
        """.trimIndent()
        val headers = createWebhookHeaders(ShipbobWebhookTopic.SHIPPED.value, body)

        val result = shipbobWebhookApi.handleWebhook(headers, body)

        assertThat(result).isTrue()
        with(jobPublisher.publishedJobs<ShipbobOrderShippedEventJob>().single()) {
            assertThat(shipmentCosts).hasSize(2)
            assertThat(shipmentCosts).containsEntry(shipmentId1, shipmentCost(5.0))
            assertThat(shipmentCosts).containsEntry(shipmentId2, shipmentCost(8.75))
        }
        assertNull(shipbobServiceApi.getSearchTransactionsCalls().single().cursor)
    }

    private fun shipmentCost(
        amount: Double,
        surcharges: List<ShipbobShipmentSurcharge> = listOf(),
    ): ShipbobShipmentCost = ShipbobShipmentCost(
        amount = amount,
        currencyCode = "USD",
        surcharges = surcharges,
        residentialSurchargeMissing = true,
    )

    @Test
    fun `handleWebhook throws when order shipped payload has no shipments`() {
        val body = """{"id": 12345, "order_number": "bo_b4rh", "reference_id": "$FULFILLMENT_REQUEST_REFERENCE_ID"}"""
        val headers = createWebhookHeaders(ShipbobWebhookTopic.SHIPPED.value, body)

        assertThatThrownBy {
            shipbobWebhookApi.handleWebhook(headers, body)
        }.isBadRequest("order.shipped webhook has no shipments")

        assertThat(jobPublisher.publishedJobs<ShipbobOrderShippedEventJob>()).isEmpty()
    }

    @Test
    fun `handleWebhook throws BadRequestException for order shipped event with empty shipments`() {
        val body = """{"id": 12345, "order_number": "bo_nf3h", "reference_id": "$FULFILLMENT_REQUEST_REFERENCE_ID", "shipments": []}"""
        val headers = createWebhookHeaders(ShipbobWebhookTopic.SHIPPED.value, body)

        assertThatThrownBy {
            shipbobWebhookApi.handleWebhook(headers, body)
        }.isBadRequest("order.shipped webhook has no shipments")

        assertThat(jobPublisher.publishedJobs<ShipbobOrderShippedEventJob>()).isEmpty()
    }

    @Test
    fun `handleWebhook returns 400 when billing data is unavailable`() {
        val shipmentId = 77
        val body = """
            {
                "id": 12345,
                "order_number": "bo_nfhr4",
                "reference_id": "freq_prod_test",
                "shipments": [{"id": $shipmentId, "tracking": {"carrier": "USPS", "tracking_number": "TRK001"}}]
            }
        """.trimIndent()
        val headers = createWebhookHeaders(ShipbobWebhookTopic.SHIPPED.value, body)

        assertThatThrownBy {
            shipbobWebhookApi.handleWebhook(headers, body)
        }.isBadRequest("Billing data not yet available for shipment $shipmentId")

        assertThat(jobPublisher.publishedJobs<ShipbobOrderShippedEventJob>()).isEmpty()
    }

    @Test
    fun `saves every box without a billing lookup and publishes one push job`() {
        settingsMutator.writeSingleValue(ENABLE_SHIPBOB_WEBHOOK_SAVES_BOXES_FOR_BRANDS_261202, true)
        val fulfillmentRequestToken = createBrandOrderFulfillmentRequest()
        val body = orderShippedBody(
            fulfillmentRequestToken,
            """{"id": 501, "tracking": {"carrier": "USPS", "tracking_number": "TRK501"}}""",
            """{"id": 502}""",
        )

        val result = handleOrderShipped(body)

        assertThat(result).isTrue()
        assertThat(storedBoxes(fulfillmentRequestToken)).containsExactlyInAnyOrder(
            StoredBox(externalShipmentId = "501", trackingCode = "TRK501", isLinked = false),
            StoredBox(externalShipmentId = "502", trackingCode = null, isLinked = false),
        )
        assertThat(jobPublisher.publishedJobs<ShipbobShipmentPushJob>())
            .containsExactly(ShipbobShipmentPushJob(fulfillmentRequestToken))
        assertThat(jobPublisher.publishedJobs<ShipbobOrderShippedEventJob>()).isEmpty()
        assertThat(shipbobServiceApi.getSearchTransactionsCalls()).isEmpty()
    }

    @Test
    fun `keeps the billing lookup for a brand with box saving off`() {
        val fulfillmentRequestToken = createBrandOrderFulfillmentRequest()

        assertBillingLookupWithoutSavedBoxes(fulfillmentRequestToken)
    }

    @Test
    fun `keeps the billing lookup for a batched fulfillment request with box saving off for batches`() {
        settingsMutator.writeSingleValue(ENABLE_SHIPBOB_WEBHOOK_SAVES_BOXES_FOR_BRANDS_261202, true)

        assertBillingLookupWithoutSavedBoxes(createBatchedFulfillmentRequest())
    }

    @Test
    fun `saves the boxes of a batched fulfillment request with box saving on for batches`() {
        settingsMutator.writeSingleValue(ENABLE_SHIPBOB_WEBHOOK_SAVES_BOXES_FOR_BATCHES_261202, true)
        val fulfillmentRequestToken = createBatchedFulfillmentRequest()
        val body = orderShippedBody(fulfillmentRequestToken, """{"id": 701, "tracking": {"carrier": "USPS", "tracking_number": "TRK701"}}""")

        assertThat(handleOrderShipped(body)).isTrue()
        assertThat(storedBoxes(fulfillmentRequestToken))
            .containsExactly(StoredBox(externalShipmentId = "701", trackingCode = "TRK701", isLinked = false))
        assertThat(jobPublisher.publishedJobs<ShipbobShipmentPushJob>())
            .containsExactly(ShipbobShipmentPushJob(fulfillmentRequestToken))
        assertThat(shipbobServiceApi.getSearchTransactionsCalls()).isEmpty()
    }

    private fun assertBillingLookupWithoutSavedBoxes(fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>) {
        val body = orderShippedBody(fulfillmentRequestToken, """{"id": 601, "tracking": {"carrier": "USPS", "tracking_number": "TRK601"}}""")

        assertThatThrownBy { handleOrderShipped(body) }.isBadRequest("Billing data not yet available for shipment 601")

        assertThat(shipbobServiceApi.getSearchTransactionsCalls()).isNotEmpty()
        assertThat(storedBoxes(fulfillmentRequestToken)).isEmpty()
        assertThat(jobPublisher.publishedJobs<ShipbobShipmentPushJob>()).isEmpty()
    }

    private fun handleOrderShipped(body: String): Boolean = actionScopedRequestInformationProvider.enteringActionScope {
        shipbobWebhookApi.handleWebhook(createWebhookHeaders(ShipbobWebhookTopic.SHIPPED.value, body), body)
    }

    private fun orderShippedBody(fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>, vararg shipments: String): String =
        """{"id": 12345, "reference_id": "${fulfillmentRequestToken.id}", "shipments": [${shipments.joinToString(",")}]}"""

    private fun createBrandOrderFulfillmentRequest(): Token<FULFILLMENT_REQUEST> {
        val brandOrderToken = shippingBrandOrderSeeder.create(
            retailerToken = shippingRetailerSeeder.create(),
            brandToken = Token.generate<BRAND>(),
        )
        return createFulfillmentRequest(Token.generate(), sourceOrderReferenceId = brandOrderToken.id)
    }

    private fun createBatchedFulfillmentRequest(): Token<FULFILLMENT_REQUEST> {
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        return createFulfillmentRequest(fulfillmentOrderToken, sourceOrderReferenceId = fulfillmentOrderToken.id)
    }

    private fun createFulfillmentRequest(
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
        sourceOrderReferenceId: String,
    ): Token<FULFILLMENT_REQUEST> = transactor.callPrimary { session ->
        dbFulfillmentRequestFactory.create(
            session = session,
            fulfillmentOrderToken = fulfillmentOrderToken,
            sourceOrderReferenceId = sourceOrderReferenceId,
            shippingAddressToken = Token.generate<ADDRESS>(),
            startFulfillmentAt = clock.currentDateTime(),
            totalOrderValue = moneyOf(10_000, "USD"),
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            externalOrderId = Token.generate<FULFILLMENT_ORDER>().id,
            pushStatus = PushStatus.PUSHED,
            fulfillmentStatus = FulfillmentStatus.PROCESSING,
            pushedAt = clock.currentDateTime(),
        ).token
    }

    private fun storedBoxes(fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>): List<StoredBox> =
        transactor.callPrimaryReadOnly { session ->
            FulfillmentShipmentQueries.findByFulfillmentRequestToken(session, fulfillmentRequestToken)
                .map { StoredBox(it.externalShipmentId, it.trackingCode, it.isLinked) }
        }

    private data class StoredBox(val externalShipmentId: String?, val trackingCode: String?, val isLinked: Boolean)
}
