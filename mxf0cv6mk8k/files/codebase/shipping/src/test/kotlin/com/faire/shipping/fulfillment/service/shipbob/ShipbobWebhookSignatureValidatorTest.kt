package com.faire.shipping.fulfillment.service.shipbob

import com.faire.api.UnauthorizedException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import com.faire.secret_config_vars.BackendSecretConfigKey
import org.apache.commons.codec.binary.Base64
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

// Not a real secret - used only for testing
private const val TEST_SECRET = "whsec_cMutGtNXk1UcHHqk96E8zcsYTeEkMTnl"

@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobWebhookSignatureValidatorTest {
    private lateinit var secretConfigVars: FakeSecretConfigVars
    private lateinit var validator: ShipbobWebhookSignatureValidator

    @BeforeEach
    fun setup() {
        secretConfigVars = FakeSecretConfigVars()
        secretConfigVars.overrideSecret(
            BackendSecretConfigKey.SHIPBOB_WEBHOOK_SECRET,
            TEST_SECRET,
        )
        validator = ShipbobWebhookSignatureValidator(secretConfigVars)
    }

    @Test
    fun `validateSignature succeeds with valid signature`() {
        val webhookId = "msg_test123"
        val timestamp = "1755884852"
        val body = """{"id":12345,"order_number":"ORD-123"}"""

        val signature = computeSignature(webhookId, timestamp, body)
        val headers = mapOf(
            "webhook-signature" to "v1,$signature",
            "webhook-timestamp" to timestamp,
            "webhook-id" to webhookId,
        )

        assertThatCode {
            validator.validateSignature(headers, body)
        }.doesNotThrowAnyException()
    }

    @Test
    fun `validateSignature creates correct signature with known valid data`() {
        val webhookId = "msg_38H67HADBfduUjsOmGrJuob2ulz"
        val timestamp = "1768443979"
        val body = """{"channel":{"id":55176,"name":"Privileged Access Token Thursday, February 9, 2023"},"created_date":"2024-04-08T10:25:53.9009945+00:00","financials":{"total_price":5.85},"gift_message":null,"id":15949208,"order_number":"ORD-12348","products":[{"external_line_id":0,"gtin":"string","id":4725516,"quantity":4,"quantity_unit_of_measure_code":"EA","reference_id":"TShirtBlueM","sku":"TShirtBlueM","unit_price":0.1,"upc":"string"}],"purchase_date":"2024-04-08T10:25:53.9009945+00:00","recipient":{"address":{"address1":"123 Main St","address2":"Suite 100","city":"Anytown","company_name":"Wayne Enterprises","country":"US","state":"NY","zip_code":"12345"},"email":"john.doe@example.com","name":"John Doe co Wayne Enterprises","phone_number":"123-456-7890"},"reference_id":"ORD-12348","retailer_program_data":{"addresses":[],"customer_ticket_number":null,"delivery_date":null,"department":null,"do_not_ship_before_date":null,"mark_for_store":null,"purchase_order_number":null,"retailer_program_type":null,"ship_by_date":null},"shipments":[{"actual_fulfillment_date":"2024-04-08T11:17:07.122+00:00","created_date":"2024-04-08T11:13:56.9924495+00:00","delivery_date":null,"estimated_fulfillment_date":"2024-04-09T06:59:59+00:00","estimated_fulfillment_date_status":"FulfilledOnTime","gift_message":"test message","id":101199713,"insurance_value":null,"invoice_amount":6.41,"invoice_currency_code":"USD","is_tracking_uploaded":false,"last_tracking_update_at":"2024-04-08T15:17:05+00:00","last_update_at":"2024-04-08T11:17:07.122+00:00","location":{"id":10,"name":"Moreno Valley (CA)"},"measurements":{"depth_in":4,"length_in":6,"total_weight_oz":5,"width_in":5},"order_id":15949208,"package_material_type":"Box","parent_cartons":[],"products":[{"id":4725516,"inventory_items":[{"expiration_date":"2024-08-24T14:15:22Z","id":5264253,"is_dangerous_goods":true,"lot":"22222","name":"Medium Blue T-Shirt","quantity":4,"quantity_committed":4,"serial_numbers":[]}],"name":"Medium Blue T-Shirt","reference_id":"TShirtBlueM","sku":"TShirtBlueM"}],"recipient":{"address":{"address1":"123 Main St","address2":"Suite 100","city":"Anytown","company_name":"Wayne Enterprises","country":"US","state":"NY","zip_code":"12345"},"email":"john.doe@example.com","full_name":"John Doe","name":"John Doe co Wayne Enterprises","phone_number":"123-456-7890"},"reference_id":"ORD-12348","require_signature":false,"ship_option":"Ground","status":"LabeledCreated","status_details":[],"tracking":{"bol":"string","carrier":"OSMWorldwide","carrier_service":"ParcelSelect","pro_number":"string","scac":"string","shipping_date":null,"tracking_number":"9261290306529427911297","tracking_url":"https://tools.usps.com/go/TrackConfirmAction!input.action?tRef=qt&tLc=0&tLabels=9261290306529427911297"}}],"shipping_method":"Standard","shipping_terms":{"carrier_type":null,"payment_term":null},"status":"Processing","tags":[{"name":"Handling instructions","value":"Fragile"}],"type":"DTC"}"""

        val signature = computeSignature(webhookId, timestamp, body)

        // Verify signature matches expected known value
        assertThat(signature).isEqualTo("FFWwwzLJLISRSjrv18EPjGB8l2EQ42X2o+Tk1re5BRQ=")

        val headers = mapOf(
            "webhook-signature" to "v1,$signature",
            "webhook-timestamp" to timestamp,
            "webhook-id" to webhookId,
        )

        assertThatCode {
            validator.validateSignature(headers, body)
        }.doesNotThrowAnyException()
    }

    @Test
    fun `validateSignature throws UnauthorizedException when signature is missing`() {
        val headers = mapOf(
            "webhook-timestamp" to "1755884852",
            "webhook-id" to "msg_test123",
        )
        val body = """{"id":12345}"""

        assertThatThrownBy {
            validator.validateSignature(headers, body)
        }
            .isInstanceOf(UnauthorizedException::class.java)
            .hasMessageContaining("Missing webhook signature")
    }

    @Test
    fun `validateSignature throws UnauthorizedException when timestamp is missing`() {
        val headers = mapOf(
            "webhook-signature" to "v1,someSignature",
            "webhook-id" to "msg_test123",
        )
        val body = """{"id":12345}"""

        assertThatThrownBy {
            validator.validateSignature(headers, body)
        }
            .isInstanceOf(UnauthorizedException::class.java)
            .hasMessageContaining("Missing webhook timestamp")
    }

    @Test
    fun `validateSignature throws UnauthorizedException when webhook ID is missing`() {
        val headers = mapOf(
            "webhook-signature" to "v1,someSignature",
            "webhook-timestamp" to "1755884852",
        )
        val body = """{"id":12345}"""

        assertThatThrownBy {
            validator.validateSignature(headers, body)
        }
            .isInstanceOf(UnauthorizedException::class.java)
            .hasMessageContaining("Missing webhook ID")
    }

    @Test
    fun `validateSignature throws UnauthorizedException when signature format is invalid`() {
        val headers = mapOf(
            "webhook-signature" to "invalidFormat",
            "webhook-timestamp" to "1755884852",
            "webhook-id" to "msg_test123",
        )
        val body = """{"id":12345}"""

        assertThatThrownBy {
            validator.validateSignature(headers, body)
        }
            .isInstanceOf(UnauthorizedException::class.java)
            .hasMessageContaining("Invalid signature format")
    }

    @Test
    fun `validateSignature throws UnauthorizedException when signature version is wrong`() {
        val headers = mapOf(
            "webhook-signature" to "v2,someSignature",
            "webhook-timestamp" to "1755884852",
            "webhook-id" to "msg_test123",
        )
        val body = """{"id":12345}"""

        assertThatThrownBy {
            validator.validateSignature(headers, body)
        }
            .isInstanceOf(UnauthorizedException::class.java)
            .hasMessageContaining("Invalid signature format")
    }

    @Test
    fun `validateSignature throws UnauthorizedException when signature is invalid`() {
        val headers = mapOf(
            "webhook-signature" to "v1,invalidSignature",
            "webhook-timestamp" to "1755884852",
            "webhook-id" to "msg_test123",
        )
        val body = """{"id":12345}"""

        assertThatThrownBy {
            validator.validateSignature(headers, body)
        }
            .isInstanceOf(UnauthorizedException::class.java)
            .hasMessageContaining("Invalid webhook signature")
    }

    @Test
    fun `validateSignature throws UnauthorizedException when body is tampered`() {
        val webhookId = "msg_test123"
        val timestamp = "1755884852"
        val originalBody = """{"id":12345,"order_number":"ORD-123"}"""
        val tamperedBody = """{"id":99999,"order_number":"ORD-123"}"""

        val signature = computeSignature(webhookId, timestamp, originalBody)
        val headers = mapOf(
            "webhook-signature" to "v1,$signature",
            "webhook-timestamp" to timestamp,
            "webhook-id" to webhookId,
        )

        assertThatThrownBy {
            validator.validateSignature(headers, tamperedBody)
        }
            .isInstanceOf(UnauthorizedException::class.java)
            .hasMessageContaining("Invalid webhook signature")
    }

    @Test
    fun `validateSignature works with case-insensitive header lookup`() {
        val webhookId = "msg_test123"
        val timestamp = "1755884852"
        val body = """{"id":12345,"order_number":"ORD-123"}"""

        val signature = computeSignature(webhookId, timestamp, body)
        val headers = mapOf(
            "Webhook-Signature" to "v1,$signature",
            "WEBHOOK-TIMESTAMP" to timestamp,
            "webhook-ID" to webhookId,
        )

        assertThatCode {
            validator.validateSignature(headers, body)
        }.doesNotThrowAnyException()
    }

    @Test
    fun `validateSignature throws UnauthorizedException when secret is not configured`() {
        secretConfigVars.overrideSecret(
            BackendSecretConfigKey.SHIPBOB_WEBHOOK_SECRET,
            "",
        )
        validator = ShipbobWebhookSignatureValidator(secretConfigVars)

        val headers = mapOf(
            "webhook-signature" to "v1,someSignature",
            "webhook-timestamp" to "1755884852",
            "webhook-id" to "msg_test123",
        )
        val body = """{"id":12345}"""

        assertThatThrownBy {
            validator.validateSignature(headers, body)
        }
            .isInstanceOf(UnauthorizedException::class.java)
            .hasMessageContaining("Webhook secret not configured")
    }

    @Test
    fun `validateSignature supports multiple space-delimited signatures`() {
        val webhookId = "msg_test123"
        val timestamp = "1755884852"
        val body = """{"id":12345,"order_number":"ORD-123"}"""

        val validSignature = computeSignature(webhookId, timestamp, body)
        val headers = mapOf(
            // Multiple signatures separated by spaces (e.g., from key rotation)
            "webhook-signature" to "v1,invalidSig1 v1,$validSignature v1,invalidSig2",
            "webhook-timestamp" to timestamp,
            "webhook-id" to webhookId,
        )

        assertThatCode {
            validator.validateSignature(headers, body)
        }.doesNotThrowAnyException()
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
}
