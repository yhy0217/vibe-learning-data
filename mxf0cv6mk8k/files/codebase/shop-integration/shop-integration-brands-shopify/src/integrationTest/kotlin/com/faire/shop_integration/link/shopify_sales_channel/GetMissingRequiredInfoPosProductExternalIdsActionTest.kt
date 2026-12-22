package com.faire.shop_integration.link.shopify_sales_channel

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.proto.shopify.ShopifyImage
import com.faire.shop_integration.ShopifySalesChannelBannerType
import com.faire.shop_integration.ShopifySalesChannelBannerType.MISSING_REQUIRED_INFO_BRAND_PORTAL
import com.faire.shop_integration.ShopifySalesChannelBannerType.MISSING_REQUIRED_INFO_SALES_CHANNEL
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.integration.ShopifyIntegrationTester
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

/**
 * Minimum viable integration coverage for the two GetMissingRequiredInfoPosProductExternalIds ingress
 * points (brand-portal UserSession auth and shopify-sales-channel service auth): proves the full
 * Shopify pull -> validation -> retrieval pipeline is wired end to end for each. Validation-flag
 * computation is covered by ShopifyPosProductValidationTest; retrieval and banner-dismissal filtering
 * logic is covered by the BrandPosProductServiceTest component test.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_OTHER)
internal class GetMissingRequiredInfoPosProductExternalIdsActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyIntegrationTester: ShopifyIntegrationTester

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandShopifyClient: FakeShopifyClient

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .faireBrandCurrency(CurrencyUnit.EUR)
            .buildBrandTester()

        brandShopifyClient = brandsPosTester.getShopifyClient()
    }

    @Test
    fun `get pos product ids which don't have images in brand portal`() {
        assertProductsMissingImagesAreRetrieved(MISSING_REQUIRED_INFO_BRAND_PORTAL)
    }

    @Test
    fun `get pos product ids which don't have images in sales channel`() {
        assertProductsMissingImagesAreRetrieved(MISSING_REQUIRED_INFO_SALES_CHANNEL)
    }

    private fun assertProductsMissingImagesAreRetrieved(bannerType: ShopifySalesChannelBannerType) {
        val shopifyProduct1 = brandShopifyClient.addProduct(
            product = TestShopifyProducts.buildShopifyProductWithConditions(id = 123, productImageMissing = true),
            enrich = true,
        )
        val shopifyProduct2 = brandShopifyClient.addProduct(
            product = TestShopifyProducts.buildShopifyProductWithConditions(id = 456, productImageMissing = true),
            enrich = true,
        )
        shopifyIntegrationTester.runPullTasks()

        assertThat(brandsPosTester.getMissingRequiredInfoPosProductIds(bannerType)).containsExactlyInAnyOrder(
            shopifyProduct1.id!!.toString(),
            shopifyProduct2.id!!.toString(),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandShopifyClient.updateProduct(
            shopifyProduct1.copy(
                images = listOf(ShopifyImage(id = 789, productId = shopifyProduct1.id)),
                updatedAt = clock.currentInstant().toString(),
            ),
        )
        shopifyIntegrationTester.runPullTasks()
        assertThat(brandsPosTester.getMissingRequiredInfoPosProductIds(bannerType)).containsExactly(
            shopifyProduct2.id!!.toString(),
        )
    }
}
