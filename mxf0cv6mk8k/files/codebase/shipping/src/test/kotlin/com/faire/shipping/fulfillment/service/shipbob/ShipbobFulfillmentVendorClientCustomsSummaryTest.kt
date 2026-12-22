package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.SecretString
import com.faire.persistence.Transactor
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.settings.FulfillmentSetting.DISABLE_SHIPBOB_BARCODE_SYNC_260410
import com.faire.settings.FulfillmentSetting.DISABLE_SHIPBOB_TESTER_BARCODE_SYNC_260817
import com.faire.settings.FulfillmentSetting.ENABLE_SHIPBOB_AI_CUSTOMS_DESCRIPTION_SUMMARIZATION_260402
import com.faire.settings.Settings
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.service.FulfillmentCreateProductOption
import com.faire.shipping.fulfillment.service.FulfillmentCreateProductRequest
import com.faire.shipping.fulfillment.service.FulfillmentUpdateProductOption
import com.faire.shipping.fulfillment.service.FulfillmentUpdateProductRequest
import com.faire.vendor.portkey.FakePortkeyClient
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.ShipbobGson
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val CUSTOMS_DESCRIPTION_MAX_LENGTH = 125
private val SUMMARY_AT_LIMIT = "a".repeat(CUSTOMS_DESCRIPTION_MAX_LENGTH)
private val DESCRIPTION_ABOVE_LIMIT = "b".repeat(CUSTOMS_DESCRIPTION_MAX_LENGTH + 1)

@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobFulfillmentVendorClientCustomsSummaryTest {
    private val brandToken = Token.generate<BRAND>()
    private val transactor = mockk<Transactor>(relaxed = true)
    private val shipbobServiceApi = FakeShipbobServiceApi()
    private val portkeyClient = FakePortkeyClient()
    private val fulfillmentAuthenticationService = mockk<FulfillmentAuthenticationService>()
    private val settings = mockk<Settings>()
    private val env = FakeEnv()
    private val client = createShipbobFulfillmentVendorClient(
        transactor = transactor,
        dbFulfillmentProductVendorMatchesFactory = DbFulfillmentProductVendorMatches.Factory(),
        clock = TestClock(),
        shipbobServiceApi = shipbobServiceApi,
        fulfillmentAuthenticationService = fulfillmentAuthenticationService,
        orderRequestConverter = ShipbobOrderRequestConverter(),
        secretConfigVars = mockk<SecretConfigVars>(),
        settings = settings,
        shipbobCustomsDescriptionAiSummarizer = ShipbobCustomsDescriptionAiSummarizer(settings, portkeyClient),
        gson = ShipbobGson.create(),
        env = env,
        shipbobChannelResolver = ShipbobChannelResolver(shipbobServiceApi, env),
    )
    private val product = FulfillmentCreateProductRequest(
        productToken = Token.generate(),
        name = "Test Product",
        unitMultiplier = 1,
        madeInCountry = null,
        description = DESCRIPTION_ABOVE_LIMIT,
        options = listOf(
            FulfillmentCreateProductOption(
                productOptionToken = Token.generate(),
                name = "Test Option",
                hasTesters = false,
                sku = "TEST-SKU",
                gtin = "TEST-GTIN",
                tariffCode = "1234567890",
            ),
        ),
    )

    @BeforeEach
    fun setup() {
        every { fulfillmentAuthenticationService.getAccessToken(brandToken, any()) } returns SecretString("access-token")
        every { settings.get(brandToken, DISABLE_SHIPBOB_BARCODE_SYNC_260410) } returns false
        every { settings.get(brandToken, DISABLE_SHIPBOB_TESTER_BARCODE_SYNC_260817) } returns false
        every { settings.get(brandToken, ENABLE_SHIPBOB_AI_CUSTOMS_DESCRIPTION_SUMMARIZATION_260402) } returns true
        portkeyClient.nextLegacyChatContent = SUMMARY_AT_LIMIT
    }

    @Test
    fun `createVendorProduct omits long customs description when AI summarization is disabled`() {
        every { settings.get(brandToken, ENABLE_SHIPBOB_AI_CUSTOMS_DESCRIPTION_SUMMARIZATION_260402) } returns false

        client.createVendorProduct(brandToken = brandToken, product = product)

        val customs = shipbobServiceApi.getLastCreatedProduct().variants.single().customs
        assertThat(customs?.description).isNull()
        assertThat(portkeyClient.chatCompletionRequests).isEmpty()
    }

    @Test
    fun `createVendorProduct summarizes once each for the regular product and the tester product`() {
        client.createVendorProduct(
            brandToken = brandToken,
            product = product.copy(options = twoOptions(hasTesters = true)),
        )

        assertThat(portkeyClient.chatCompletionRequests).hasSize(2)
        val products = shipbobServiceApi.getProducts()
        assertThat(products.map { it.name }).containsExactlyInAnyOrder("Each | ${product.name}", "${product.name} - Tester")
        assertThat(products).allSatisfy { createdProduct ->
            assertThat(createdProduct.variants.map { it.customs?.description })
                .containsExactly(SUMMARY_AT_LIMIT, SUMMARY_AT_LIMIT)
        }
    }

    @Test
    fun `createVendorProduct sends the AI summary as the customs description`() {
        client.createVendorProduct(brandToken = brandToken, product = product)

        val customs = shipbobServiceApi.getLastCreatedProduct().variants.single().customs
        assertThat(customs?.description).isEqualTo(SUMMARY_AT_LIMIT)
        with(portkeyClient.chatCompletionRequests.single()) {
            assertThat(model).isEqualTo("gpt-5.6-luna")
            assertThat(reasoning_effort).isEqualTo("medium")
            assertThat(temperature).isNull()
            assertThat(maxTokens).isNull()
            assertThat(messages.map { it.role }).containsExactly("system", "user")
            assertThat(messages.last().content).isEqualTo(DESCRIPTION_ABOVE_LIMIT)
        }
    }

    @Test
    fun `updateVendorProduct summarizes once for multiple variants`() {
        val options = twoOptions(hasTesters = false)
        val createdProduct = client.createVendorProduct(
            brandToken = brandToken,
            product = product.copy(description = null, options = options),
        )
        val vendorOptionIds = createdProduct.options.associate { it.productOptionToken to it.id.toString() }
        every { transactor.callReplicaReadOnly<Any>(any()) } returns (createdProduct.vendorId to vendorOptionIds)

        client.updateVendorProduct(
            brandToken = brandToken,
            product = FulfillmentUpdateProductRequest(
                productToken = product.productToken,
                name = product.name,
                description = DESCRIPTION_ABOVE_LIMIT,
                unitMultiplier = product.unitMultiplier,
                madeInCountry = product.madeInCountry,
                options = options.map { option ->
                    FulfillmentUpdateProductOption(
                        productOptionToken = option.productOptionToken,
                        name = option.name,
                        hasTesters = option.hasTesters,
                        sku = option.sku,
                        gtin = option.gtin,
                        tariffCode = option.tariffCode,
                    )
                },
            ),
        )

        assertThat(portkeyClient.chatCompletionRequests).hasSize(1)
        assertThat(shipbobServiceApi.getUpdateProductRequests().single().variants.map { it.customs?.description })
            .containsExactly(SUMMARY_AT_LIMIT, SUMMARY_AT_LIMIT)
    }

    private fun twoOptions(hasTesters: Boolean): List<FulfillmentCreateProductOption> {
        val firstOption = product.options.single().copy(hasTesters = hasTesters)
        return listOf(
            firstOption,
            firstOption.copy(
                productOptionToken = Token.generate(),
                name = "Second Option",
                sku = "SECOND-SKU",
                gtin = "SECOND-GTIN",
            ),
        )
    }
}
