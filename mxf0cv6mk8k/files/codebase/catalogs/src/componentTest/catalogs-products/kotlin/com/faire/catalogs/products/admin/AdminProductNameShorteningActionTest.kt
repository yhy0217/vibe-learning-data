package com.faire.catalogs.products.admin

import com.faire.api.isBadRequest
import com.faire.catalogs.products.admin.endpoint.AdminProductNameShorteningAction
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.ai_bridge.ProductNameShorteningRequest
import com.faire.vendor.portkey.FakePortkeyClient
import com.faire.vendor.portkey.FakePortkeyModule
import com.google.inject.Guice
import com.google.inject.Stage
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Validation coverage for the admin Product Summarizer endpoint, matching
 * ai-bridge `ProductNameShorteningFlowValidationTest`. Shortening behaviour is covered in
 * `ProductNameShorteningClientTest`.
 */
@TagProductArea(ProductArea.CSV_IMPORT)
internal class AdminProductNameShorteningActionTest {
    private lateinit var action: AdminProductNameShorteningAction
    private lateinit var portkeyClient: FakePortkeyClient

    @BeforeEach
    fun setUp() {
        val injector = Guice.createInjector(Stage.PRODUCTION, FakePortkeyModule)
        action = injector.getInstance(AdminProductNameShorteningAction::class.java)
        portkeyClient = injector.getInstance(FakePortkeyClient::class.java)
        portkeyClient.reset()
        portkeyClient.nextLegacyChatContent = "Short Name"
    }

    @Test
    fun `valid request is valid`() {
        assertThatCode { action.shortenProductName(VALID_REQUEST) }.doesNotThrowAnyException()
    }

    @Test
    fun `product name needs to be provided and not blank`() {
        assertThatThrownBy {
            action.shortenProductName(VALID_REQUEST.copy(productName = ""))
        }.isBadRequest("productName cannot be null or empty")

        assertThatThrownBy {
            action.shortenProductName(VALID_REQUEST.copy(productName = " "))
        }.isBadRequest("productName cannot be null or empty")

        assertThatThrownBy {
            action.shortenProductName(VALID_REQUEST.copy(productName = null))
        }.isBadRequest("productName cannot be null or empty")
    }

    @Test
    fun `brand name needs to be provided and not blank`() {
        assertThatThrownBy {
            action.shortenProductName(VALID_REQUEST.copy(brandName = ""))
        }.isBadRequest("brandName cannot be null or empty")

        assertThatThrownBy {
            action.shortenProductName(VALID_REQUEST.copy(brandName = " "))
        }.isBadRequest("brandName cannot be null or empty")

        assertThatThrownBy {
            action.shortenProductName(VALID_REQUEST.copy(brandName = null))
        }.isBadRequest("brandName cannot be null or empty")
    }

    @Test
    fun `runId needs to be provided and not blank`() {
        assertThatThrownBy {
            action.shortenProductName(VALID_REQUEST.copy(runId = ""))
        }.isBadRequest("runId cannot be null or empty")

        assertThatThrownBy {
            action.shortenProductName(VALID_REQUEST.copy(runId = " "))
        }.isBadRequest("runId cannot be null or empty")

        assertThatThrownBy {
            action.shortenProductName(VALID_REQUEST.copy(runId = null))
        }.isBadRequest("runId cannot be null or empty")
    }

    @Test
    fun `a proper brand token needs to be provided`() {
        assertThatThrownBy {
            action.shortenProductName(VALID_REQUEST.copy(brandToken = ""))
        }.isBadRequest()

        assertThatThrownBy {
            action.shortenProductName(VALID_REQUEST.copy(brandToken = " "))
        }.isBadRequest()

        assertThatThrownBy {
            action.shortenProductName(VALID_REQUEST.copy(brandToken = null))
        }.isBadRequest()

        assertThatThrownBy {
            action.shortenProductName(VALID_REQUEST.copy(brandToken = "not_a_brand_token"))
        }.isBadRequest()

        assertThatCode {
            action.shortenProductName(VALID_REQUEST.copy(brandToken = "b_123456"))
        }.doesNotThrowAnyException()
    }

    @Test
    fun `shortens long product name via Portkey`() {
        val longName = "A".repeat(61)
        portkeyClient.nextLegacyChatContent = "Short Name"

        val response = action.shortenProductName(
            VALID_REQUEST.copy(productName = longName, brandToken = "b_testbrandtoken"),
        )

        assertThat(response.originalProductName).isEqualTo(longName)
        assertThat(response.shortenedProductName).isEqualTo("Short Name")
        assertThat(response.isSuccessful).isTrue()
        assertThat(portkeyClient.lastChatCompletionApplicationName).isEqualTo("product-name-summarizer")
        assertThat(portkeyClient.chatCompletionRequests).hasSize(1)
    }

    @Test
    fun `applies terms_to_omit before Portkey`() {
        val longName = "OmitMe " + "A".repeat(61)
        portkeyClient.nextLegacyChatContent = "Short Name"

        action.shortenProductName(
            VALID_REQUEST.copy(
                productName = longName,
                brandToken = "b_testbrandtoken",
                termsToOmit = listOf("OmitMe"),
            ),
        )

        val userMessage = portkeyClient.chatCompletionRequests.single().messages!!.first { it.role == "user" }
        assertThat(userMessage.content).isEqualTo("A".repeat(61))
    }
}

private val VALID_REQUEST = ProductNameShorteningRequest(
    brandToken = Token.generate<BRAND>().id,
    brandName = "A brand name",
    productName = "A".repeat(61),
    runId = "A run id",
)
