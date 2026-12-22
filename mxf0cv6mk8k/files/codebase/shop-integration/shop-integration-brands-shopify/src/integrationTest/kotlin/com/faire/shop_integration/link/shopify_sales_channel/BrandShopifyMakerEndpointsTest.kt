package com.faire.shop_integration.link.shopify_sales_channel

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.GlobalTestSessionDataProvider
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.authentication.FaireAuthModule
import com.faire.shop_integration.GetPosProductCountSummaryResponse
import com.faire.shop_integration.authentication.shopify.BrandsShopifyAuthenticationModule
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.integration.ShopifyIntegrationTester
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
import org.junit.jupiter.api.Test

private const val PRODUCT_COUNT_SUMMARY_PATH = "$API_BRAND_PATH/product-count-summary"
private const val SECOND_SHOPIFY_STORE_ID = "maker-endpoints-test-store-2"
private const val RETRY_BRAND_SETUP_PATH = "$API_BRAND_PATH/retry-brand-setup"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class BrandShopifyMakerEndpointsTest {
    @MiskTestModule
    val module: Module = object : Module by Modules.override(TestBrandsShopifyModule()).with(
        object : KAbstractModule() {
            override fun configure() {
                install(BrandsShopifyAuthenticationModule())
                install(FaireAuthModule())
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
    private lateinit var shopifyIntegrationTester: ShopifyIntegrationTester

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var gson: Gson

    @Test
    fun `product count summary returns each session brand's own counts`() {
        val firstSession = sessionDataProvider.setBrandUser()
        val firstBrandTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .brand(firstSession.brandToken!!)
            .completeIntegrationOnboarding()
            .buildBrandTester()
        val secondSession = sessionDataProvider.setBrandUser()
        val secondBrandTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .brand(secondSession.brandToken!!)
            .shopifyStoreId(SECOND_SHOPIFY_STORE_ID)
            .completeIntegrationOnboarding()
            .buildBrandTester()
        firstBrandTester.getShopifyClient().addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 1),
            enrich = true,
        )
        firstBrandTester.getShopifyClient().addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 2),
            enrich = true,
        )
        firstBrandTester.getShopifyClient().addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 3, productImageMissing = true),
            enrich = true,
        )
        secondBrandTester.getShopifyClient().addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 4),
            enrich = true,
        )
        shopifyIntegrationTester.runPullTasks()

        sessionDataProvider.set(firstSession)
        val firstSummary = getProductCountSummary()
        sessionDataProvider.set(secondSession)
        val secondSummary = getProductCountSummary()

        assertThat(firstSummary.posProductAvailableCount).isEqualTo(3)
        assertThat(firstSummary.missingRequiredInfoProductCount).isEqualTo(1)
        assertThat(secondSummary.posProductAvailableCount).isEqualTo(1)
        assertThat(secondSummary.missingRequiredInfoProductCount).isEqualTo(0)
        assertThat(firstSummary).isEqualTo(firstBrandTester.getPosProductCountSummary())
        assertThat(secondSummary).isEqualTo(secondBrandTester.getPosProductCountSummary())
    }

    @Test
    fun `retry brand setup is rejected for a brand with a completed setup`() {
        val session = sessionDataProvider.setBrandUser()
        shopifySalesChannelBrandLinkTesterBuilder.get()
            .brand(session.brandToken!!)
            .completeIntegrationOnboarding()
            .buildBrandTester()

        postRetryBrandSetup().use { response ->
            assertThat(response.code).isEqualTo(400)
            assertThat(response.body!!.string()).contains("initial setup already completed")
        }
    }

    @Test
    fun `product count summary returns 404 for a brand without a link`() {
        sessionDataProvider.setBrandUser()

        endpointInvoker.get(path = PRODUCT_COUNT_SUMMARY_PATH, sessionHeaderValue = null).use { response ->
            assertThat(response.code).isEqualTo(404)
            assertThat(response.body!!.string()).contains("Pos link")
        }
    }

    @Test
    fun `both routes return 401 without a brand session`() {
        sessionDataProvider.setLoggedOutUser()

        endpointInvoker.get(path = PRODUCT_COUNT_SUMMARY_PATH, sessionHeaderValue = null).use { response ->
            assertThat(response.code).isEqualTo(401)
        }
        postRetryBrandSetup().use { response ->
            assertThat(response.code).isEqualTo(401)
        }
    }

    private fun getProductCountSummary(): GetPosProductCountSummaryResponse {
        return endpointInvoker.get(path = PRODUCT_COUNT_SUMMARY_PATH, sessionHeaderValue = null).use { response ->
            assertThat(response.code).isEqualTo(200)
            gson.fromJson(response.body!!.string(), GetPosProductCountSummaryResponse::class.java)
        }
    }

    private fun postRetryBrandSetup(): Response = endpointInvoker.post(
        path = RETRY_BRAND_SETUP_PATH,
        request = mapOf<String, String>(),
        sessionHeaderValue = null,
    )
}
