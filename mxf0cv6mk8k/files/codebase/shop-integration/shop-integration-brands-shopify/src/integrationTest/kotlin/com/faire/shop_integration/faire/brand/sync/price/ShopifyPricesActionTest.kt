package com.faire.shop_integration.faire.brand.sync.price

import com.faire.capabilities.FakeCapabilitiesClient
import com.faire.capabilities.TestCapabilitiesModule
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.GlobalTestSessionDataProvider
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.authentication.FaireAuthModule
import com.faire.product.ProductBuilder
import com.faire.shop_integration.GetShopifyPricesResponse
import com.faire.shop_integration.authentication.shopify.BrandsShopifyAuthenticationModule
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.gson.Gson
import com.google.inject.Module
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okhttp3.Response
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.currency.CurrencyUnit as FaireCurrencyUnit

private const val SECOND_TEST_SHOPIFY_STORE_ID = "shopify-prices-test-store-2"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
internal class ShopifyPricesActionTest {
    @MiskTestModule
    val module: Module = object : Module by Modules.override(TestBrandsShopifyModule()).with(
        object : KAbstractModule() {
            override fun configure() {
                install(BrandsShopifyAuthenticationModule())
                install(FaireAuthModule())
                install(TestCapabilitiesModule)
                bind<SessionDataProvider>().to<GlobalTestSessionDataProvider>()
                bind<TestSessionDataProvider>().to<GlobalTestSessionDataProvider>()
            }
        },
    ) {}

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var priceSyncTestUtils: PriceSyncTestUtils

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var capabilitiesClient: FakeCapabilitiesClient

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        val session = sessionDataProvider.setBrandUser()
        grantReadCatalogProductsCapability(session)
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .brand(session.brandToken!!)
            .buildBrandTester()
    }

    @Test
    fun `returns 200 with option prices`() {
        priceSyncTestUtils.setupShopifyClient(currency = "USD", location = "USA")
        val testProducts = priceSyncTestUtils.createAndSyncProducts(brandsPosTester = brandsPosTester)
        val productToken = testProducts.faireProducts.single().token!!.toToken<PRODUCT>()
        val optionToken = testProducts.faireProducts.single().options.single().token!!

        invokeGetShopifyPrices(productToken).use { response ->
            assertThat(response.code).isEqualTo(200)
            val body = response.body!!.string()
            val parsedResponse = gson.fromJson(body, GetShopifyPricesResponse::class.java)
            with(parsedResponse) {
                assertThat(optionPrices).containsKey(optionToken)
                assertThat(optionPrices[optionToken]?.retailPrice?.currency).isEqualTo("USD")
                assertThat(optionPrices[optionToken]?.wholesalePrice?.currency).isEqualTo("USD")
                assertThat(optionPrices[optionToken]?.retailPrice?.amountCents).isEqualTo(2_000L)
                assertThat(optionPrices[optionToken]?.wholesalePrice?.amountCents).isEqualTo(1_000L)
            }
        }
    }

    @Test
    fun `returns 200 with option prices when additional currencies are present`() {
        priceSyncTestUtils.setupShopifyClient(currency = "EUR", location = "DEU")
        val testProducts = priceSyncTestUtils.createAndSyncProducts(
            brandsPosTester = brandsPosTester,
            wholesalePriceCents = 1000L,
            retailPriceCents = 2000L,
            currency = FaireCurrencyUnit.USD,
            shopifyPrice = "30.00",
        )
        val productToken = testProducts.faireProducts.single().token!!.toToken<PRODUCT>()
        val optionToken = testProducts.faireProducts.single().options.single().token!!
        priceSyncTestUtils.syncFairePricesToDatabaseMultiCurrency(
            productOptionToken = optionToken.toToken(),
            pricesByCurrency = listOf(
                FaireCurrencyUnit.EUR to (2000L to 4000L),
                FaireCurrencyUnit.USD to (1000L to 2000L),
            ),
        )
        priceSyncTestUtils.updateShopifyPrice(
            shopifyProduct = testProducts.shopifyProducts.single(),
            amount = "30.00",
            currencyCode = "USD",
        )

        invokeGetShopifyPrices(productToken).use { response ->
            assertThat(response.code).isEqualTo(200)
            val body = response.body!!.string()
            val parsedResponse = gson.fromJson(body, GetShopifyPricesResponse::class.java)
            with(parsedResponse) {
                assertThat(optionPrices).containsKey(optionToken)
                assertThat(optionPrices[optionToken]?.retailPrice?.currency).isEqualTo("USD")
                assertThat(optionPrices[optionToken]?.wholesalePrice?.currency).isEqualTo("USD")
                assertThat(optionPrices[optionToken]?.retailPrice?.amountCents).isEqualTo(3_000L)
                assertThat(optionPrices[optionToken]?.wholesalePrice?.amountCents).isEqualTo(1_500L)
            }
        }
    }

    @Test
    fun `returns 200 with empty option prices when product has no Shopify match or price data`() {
        val productToken = productBuilderProvider.get().build(brandsPosTester.brandToken).token!!.toToken<PRODUCT>()

        invokeGetShopifyPrices(productToken).use { response ->
            assertThat(response.code).isEqualTo(200)
            val body = response.body!!.string()
            val parsedResponse = gson.fromJson(body, GetShopifyPricesResponse::class.java)
            assertThat(parsedResponse.optionPrices).isEmpty()
        }
    }

    @Test
    fun `returns 401 when maker session is missing`() {
        val productToken = productBuilderProvider.get().build(brandsPosTester.brandToken).token!!.toToken<PRODUCT>()
        sessionDataProvider.setLoggedOutUser()

        invokeGetShopifyPrices(productToken, sessionHeaderValue = null).use { response ->
            assertThat(response.code).isEqualTo(401)
        }
    }

    @Test
    fun `returns 401 when maker session token is invalid`() {
        val productToken = productBuilderProvider.get().build(brandsPosTester.brandToken).token!!.toToken<PRODUCT>()
        sessionDataProvider.setLoggedOutUser()

        invokeGetShopifyPrices(productToken, sessionHeaderValue = "invalid-session-token").use { response ->
            assertThat(response.code).isEqualTo(401)
        }
    }

    @Test
    fun `returns 403 when product belongs to a different brand`() {
        priceSyncTestUtils.setupShopifyClient(currency = "USD", location = "USA")
        val originalBrandProducts = priceSyncTestUtils.createAndSyncProducts(brandsPosTester = brandsPosTester)
        val originalBrandProductToken = originalBrandProducts.faireProducts.single().token!!.toToken<PRODUCT>()
        val otherSession = sessionDataProvider.setBrandUser()
        grantReadCatalogProductsCapability(otherSession)
        shopifySalesChannelBrandLinkTesterBuilder.get()
            .brand(otherSession.brandToken!!)
            .shopifyStoreId(SECOND_TEST_SHOPIFY_STORE_ID)
            .buildBrandTester()
        sessionDataProvider.set(otherSession)

        invokeGetShopifyPrices(originalBrandProductToken).use { response ->
            assertThat(response.code).isEqualTo(403)
        }
    }

    private fun invokeGetShopifyPrices(
        productToken: Token<PRODUCT>,
        sessionHeaderValue: String? = null,
    ): Response {
        return endpointInvoker.get(
            path = "$API_BRAND_PATH/products/${productToken.id}/shopify-prices",
            sessionHeaderValue = sessionHeaderValue,
        )
    }

    private fun grantReadCatalogProductsCapability(session: SessionData) {
        capabilitiesClient.addUserCapability(
            userToken = session.userToken!!,
            capability = CapabilityEnum.READ_CATALOG_PRODUCTS,
        )
    }
}
