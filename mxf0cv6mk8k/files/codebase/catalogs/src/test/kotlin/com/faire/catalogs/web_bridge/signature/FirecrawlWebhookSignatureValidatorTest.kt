package com.faire.catalogs.web_bridge.signature

import com.faire.api.isUnauthorized
import com.faire.catalogs.web_bridge.service.signature.FirecrawlWebhookSignatureValidator
import com.faire.catalogs.web_bridge.settings.WebBridgeSecretConfigKey
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

@TagProductArea(ProductArea.WEB_BRIDGE)
internal class FirecrawlWebhookSignatureValidatorTest {
    private val secretConfigVars = FakeSecretConfigVars()
    private val validator = FirecrawlWebhookSignatureValidator(secretConfigVars)

    @BeforeEach
    fun setup() {
        secretConfigVars.overrideSecret(
            WebBridgeSecretConfigKey.FIRECRAWL_WEBHOOK_SECRET,
            WebBridgeSecretConfigKey.FIRECRAWL_WEBHOOK_SECRET.getTestValue(),
        )
    }

    @Test
    fun `validateSignature succeeds with valid signature`() {
        val requestBody = """{"id":"test-id","type":"crawl.page","success":true}"""
        val signature = generateValidSignature(requestBody)
        val headers = mapOf("X-Firecrawl-Signature" to signature)

        assertThatCode {
            validator.validateSignature(headers, requestBody)
        }.doesNotThrowAnyException()
    }

    @Test
    fun `validateSignature throws unauthorized when secret is not configured`() {
        secretConfigVars.resetOverrides()

        val requestBody = """{"id":"test-id"}"""
        val signature = "sha256=anyhash"
        val headers = mapOf("X-Firecrawl-Signature" to signature)

        assertThatThrownBy {
            validator.validateSignature(headers, requestBody)
        }.isUnauthorized("Webhook secret not configured")
    }

    @Test
    fun `validateSignature throws unauthorized for missing signature header`() {
        val requestBody = """{"id":"test-id"}"""
        val headers = mapOf<String, String>()

        assertThatThrownBy {
            validator.validateSignature(headers, requestBody)
        }.isUnauthorized("Missing webhook signature")
    }

    @Test
    fun `validateSignature throws unauthorized for blank signature`() {
        val requestBody = """{"id":"test-id"}"""
        val headers = mapOf("X-Firecrawl-Signature" to "   ")

        assertThatThrownBy {
            validator.validateSignature(headers, requestBody)
        }.isUnauthorized("Missing webhook signature")
    }

    @Test
    fun `validateSignature throws unauthorized for empty signature`() {
        val requestBody = """{"id":"test-id"}"""
        val headers = mapOf("X-Firecrawl-Signature" to "")

        assertThatThrownBy {
            validator.validateSignature(headers, requestBody)
        }.isUnauthorized("Missing webhook signature")
    }

    @Test
    fun `validateSignature throws unauthorized for invalid signature format - missing algorithm`() {
        val requestBody = """{"id":"test-id"}"""
        val signature = "abcdef123456" // Missing "sha256=" prefix
        val headers = mapOf("X-Firecrawl-Signature" to signature)

        assertThatThrownBy {
            validator.validateSignature(headers, requestBody)
        }.isUnauthorized("Invalid signature format")
    }

    @Test
    fun `validateSignature throws unauthorized for invalid signature format - wrong algorithm`() {
        val requestBody = """{"id":"test-id"}"""
        val signature = "sha1=abcdef123456" // Wrong algorithm
        val headers = mapOf("X-Firecrawl-Signature" to signature)

        assertThatThrownBy {
            validator.validateSignature(headers, requestBody)
        }.isUnauthorized("Invalid signature format")
    }

    @Test
    fun `validateSignature throws unauthorized for invalid signature format - missing equals`() {
        val requestBody = """{"id":"test-id"}"""
        val signature = "sha256abcdef123456" // Missing equals sign
        val headers = mapOf("X-Firecrawl-Signature" to signature)

        assertThatThrownBy {
            validator.validateSignature(headers, requestBody)
        }.isUnauthorized("Invalid signature format")
    }

    @Test
    fun `validateSignature throws unauthorized for incorrect hash`() {
        val requestBody = """{"id":"test-id"}"""
        val signature = "sha256=incorrecthashvalue"
        val headers = mapOf("X-Firecrawl-Signature" to signature)

        assertThatThrownBy {
            validator.validateSignature(headers, requestBody)
        }.isUnauthorized("Invalid webhook signature")
    }

    @Test
    fun `validateSignature throws unauthorized for signature of different body`() {
        val originalBody = """{"id":"test-id","type":"crawl.page"}"""
        val modifiedBody = """{"id":"different-id","type":"crawl.page"}"""
        val signature = generateValidSignature(originalBody)
        val headers = mapOf("X-Firecrawl-Signature" to signature)

        assertThatThrownBy {
            validator.validateSignature(headers, modifiedBody)
        }.isUnauthorized("Invalid webhook signature")
    }

    @Test
    fun `validateSignature throws unauthorized for case-sensitive body changes`() {
        val originalBody = """{"id":"Test-Id"}"""
        val modifiedBody = """{"id":"test-id"}"""
        val signature = generateValidSignature(originalBody)
        val headers = mapOf("X-Firecrawl-Signature" to signature)

        assertThatThrownBy {
            validator.validateSignature(headers, modifiedBody)
        }.isUnauthorized("Invalid webhook signature")
    }

    @Test
    fun `validateSignature works with complex JSON body`() {
        val requestBody = """
            {
              "id": "test-crawl-123",
              "type": "crawl.page",
              "success": true,
              "data": [
                {
                  "markdown": "# Test Content",
                  "rawHtml": "<h1>Test</h1>",
                  "metadata": {
                    "url": "https://example.com/page",
                    "title": "Test Page"
                  }
                }
              ],
              "metadata": {
                "key": "test-key",
                "brandToken": "brand_123",
                "pipelineType": "catalog-ingestion"
              },
              "timestamp": "2023-01-01T00:00:00Z"
            }
        """.trimIndent()

        val signature = generateValidSignature(requestBody)
        val headers = mapOf("X-Firecrawl-Signature" to signature)

        assertThatCode {
            validator.validateSignature(headers, requestBody)
        }.doesNotThrowAnyException()
    }

    @Test
    fun `validateSignature works with empty JSON body`() {
        val requestBody = "{}"
        val signature = generateValidSignature(requestBody)
        val headers = mapOf("X-Firecrawl-Signature" to signature)

        assertThatCode {
            validator.validateSignature(headers, requestBody)
        }.doesNotThrowAnyException()
    }

    @Test
    fun `validateSignature works with body containing special characters`() {
        val requestBody = """{"message":"Hello, World! Testing 123 @#$%^&*()"}"""
        val signature = generateValidSignature(requestBody)
        val headers = mapOf("X-Firecrawl-Signature" to signature)

        assertThatCode {
            validator.validateSignature(headers, requestBody)
        }.doesNotThrowAnyException()
    }

    @Test
    fun `validateSignature works with body containing unicode characters`() {
        val requestBody = """{"message":"Hello 世界 🌍"}"""
        val signature = generateValidSignature(requestBody)
        val headers = mapOf("X-Firecrawl-Signature" to signature)

        assertThatCode {
            validator.validateSignature(headers, requestBody)
        }.doesNotThrowAnyException()
    }

    @Test
    fun `validateSignature works with body containing newlines and spaces`() {
        val requestBody = """
            {
              "id": "test",
              "nested": {
                "field": "value"
              }
            }
        """.trimIndent()

        val signature = generateValidSignature(requestBody)
        val headers = mapOf("X-Firecrawl-Signature" to signature)

        assertThatCode {
            validator.validateSignature(headers, requestBody)
        }.doesNotThrowAnyException()
    }

    @Test
    fun `validateSignature throws unauthorized for whitespace changes in body`() {
        val originalBody = """{"id":"test"}"""
        val modifiedBody = """{"id": "test"}""" // Added space after colon
        val signature = generateValidSignature(originalBody)
        val headers = mapOf("X-Firecrawl-Signature" to signature)

        assertThatThrownBy {
            validator.validateSignature(headers, modifiedBody)
        }.isUnauthorized("Invalid webhook signature")
    }

    @Test
    fun `validateSignature works with very long body`() {
        // Create a large body with repeated content
        val largeData = (1..100).joinToString(",") { """{"id":"item$it","data":"${"x".repeat(100)}"}""" }
        val requestBody = """{"items":[$largeData]}"""
        val signature = generateValidSignature(requestBody)
        val headers = mapOf("X-Firecrawl-Signature" to signature)

        assertThatCode {
            validator.validateSignature(headers, requestBody)
        }.doesNotThrowAnyException()
    }

    @Test
    fun `validateSignature supports case-insensitive header name`() {
        val requestBody = """{"id":"test-id"}"""
        val signature = generateValidSignature(requestBody)
        val headers = mapOf("x-firecrawl-signature" to signature) // lowercase header

        assertThatCode {
            validator.validateSignature(headers, requestBody)
        }.doesNotThrowAnyException()
    }

    @Test
    fun `validateSignature signature format is exactly sha256=hexstring`() {
        val requestBody = """{"test":"data"}"""
        val validSignature = generateValidSignature(requestBody)
        val headers = mapOf("X-Firecrawl-Signature" to validSignature)

        // Valid format
        assertThat(validSignature).startsWith("sha256=")
        assertThat(validSignature.split("=")).hasSize(2)

        // Hash should be hex (lowercase)
        val hash = validSignature.split("=")[1]
        assertThat(hash).matches("[0-9a-f]+")
        assertThat(hash).hasSize(64) // SHA256 produces 64 hex characters

        // Should validate successfully
        assertThatCode {
            validator.validateSignature(headers, requestBody)
        }.doesNotThrowAnyException()
    }

    /**
     * Helper function to generate a valid signature for testing purposes.
     * Uses the same secret as WebBridgeSecretConfigKey.FIRECRAWL_WEBHOOK_SECRET.getTestValue()
     */
    private fun generateValidSignature(requestBody: String): String {
        val secret = WebBridgeSecretConfigKey.FIRECRAWL_WEBHOOK_SECRET.getTestValue()
        val secretKey = SecretKeySpec(secret.toByteArray(), "HmacSHA256")
        val mac = Mac.getInstance("HmacSHA256").apply { init(secretKey) }
        val hash = mac.doFinal(requestBody.toByteArray())
        val hexHash = hash.joinToString("") { "%02x".format(it) }
        return "sha256=$hexHash"
    }
}
