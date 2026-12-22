package com.faire.client.fake

import com.faire.catalogs.client.FakeCatalogsRPCServiceClient
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceGetProductOptionFulfillmentPreferencesBlockingServer
import com.faire.catalogs.products.fulfillment.createProductOptionFulfillmentPreferences
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.products.fulfillment.FulfillmentPreferences.FulfilledByFaireOutOfStockBehavior.CONTINUE_SELLING_BRAND_FULFILLED
import com.faire.proto.products.fulfillment.GetProductFulfillmentPreferencesRequest
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FakeCatalogsRPCServiceGetProductOptionFulfillmentPreferencesBlockingServerTest {

    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeCatalogsRPCServiceBlockingServerTestModule)
        }
    }

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var catalogsRPCServiceGetProductOptionFulfillmentPreferencesBlockingServer:
        FakeCatalogsRPCServiceGetProductOptionFulfillmentPreferencesBlockingServer

    @Inject
    private lateinit var catalogsRPCServiceClient: FakeCatalogsRPCServiceClient

    @Test
    fun `returns fulfillment preferences for known product option tokens`() {
        val brandToken: Token<BRAND> = Token.generate()
        val productToken: Token<PRODUCT> = Token.generate()
        val productOptionToken: Token<PRODUCT_OPTION> = Token.generate()

        serviceEventFixture.createProductOptionFulfillmentPreferences(
            productOptionToken = productOptionToken,
            productToken = productToken,
            brandToken = brandToken,
            fulfillmentBarcodes = listOf("0123456789012"),
            fulfilledByFaireOutOfStockBehavior = CONTINUE_SELLING_BRAND_FULFILLED,
        )

        val response = catalogsRPCServiceGetProductOptionFulfillmentPreferencesBlockingServer
            .GetProductOptionFulfillmentPreferences(
                GetProductFulfillmentPreferencesRequest(
                    productOptionTokens = listOf(productOptionToken.id),
                ),
            )

        assertThat(response.fulfillmentPreferencesByOptionToken).hasSize(1)
        val preferences = response.fulfillmentPreferencesByOptionToken.getValue(productOptionToken.id)
        assertThat(preferences.productOptionToken).isEqualTo(productOptionToken.id)
        assertThat(preferences.fulfillmentBarcodes).containsExactly("0123456789012")
        assertThat(preferences.fulfilledByFaireOutOfStockBehavior).isEqualTo(CONTINUE_SELLING_BRAND_FULFILLED)
    }

    @Test
    fun `returns empty map for unknown product option tokens`() {
        val productOptionToken: Token<PRODUCT_OPTION> = Token.generate()

        val response = catalogsRPCServiceGetProductOptionFulfillmentPreferencesBlockingServer
            .GetProductOptionFulfillmentPreferences(
                GetProductFulfillmentPreferencesRequest(
                    productOptionTokens = listOf(productOptionToken.id),
                ),
            )

        assertThat(response.fulfillmentPreferencesByOptionToken).isEmpty()
    }

    @Test
    fun `returns preferences only for tokens with stored events`() {
        val brandToken: Token<BRAND> = Token.generate()
        val productToken: Token<PRODUCT> = Token.generate()
        val knownToken: Token<PRODUCT_OPTION> = Token.generate()
        val unknownToken: Token<PRODUCT_OPTION> = Token.generate()

        serviceEventFixture.createProductOptionFulfillmentPreferences(
            productOptionToken = knownToken,
            productToken = productToken,
            brandToken = brandToken,
            fulfillmentBarcodes = listOf("abc-123"),
        )

        val response = catalogsRPCServiceGetProductOptionFulfillmentPreferencesBlockingServer
            .GetProductOptionFulfillmentPreferences(
                GetProductFulfillmentPreferencesRequest(
                    productOptionTokens = listOf(knownToken.id, unknownToken.id),
                ),
            )

        assertThat(response.fulfillmentPreferencesByOptionToken).hasSize(1)
        assertThat(response.fulfillmentPreferencesByOptionToken).containsKey(knownToken.id)
        assertThat(response.fulfillmentPreferencesByOptionToken).doesNotContainKey(unknownToken.id)
    }

    @Test
    fun `request recording works correctly when exception is configured`() {
        val productOptionToken: Token<PRODUCT_OPTION> = Token.generate()
        val request = GetProductFulfillmentPreferencesRequest(
            productOptionTokens = listOf(productOptionToken.id),
        )

        val testException = RuntimeException("Test exception")
        catalogsRPCServiceClient.throwException(
            CatalogsRPCServiceClient::GetProductOptionFulfillmentPreferences,
        ) { testException }

        assertThatThrownBy {
            catalogsRPCServiceGetProductOptionFulfillmentPreferencesBlockingServer
                .GetProductOptionFulfillmentPreferences(request)
        }.isEqualTo(testException)

        val recordedRequests = catalogsRPCServiceClient.takeRequests(
            CatalogsRPCServiceClient::GetProductOptionFulfillmentPreferences,
        )
        assertThat(recordedRequests).hasSize(1)
        assertThat(recordedRequests[0]).isEqualTo(request)
    }
}
