package com.faire.shop_integration.link.internal

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.retailers.pos.internal.GetBrandsShopifySalesChannelAppDataRequest
import com.faire.retailers.pos.internal.GetBrandsShopifySalesChannelAppDataResponse
import com.faire.retailers.pos.internal.GetBrandsShopifySalesChannelAppDataResponse.BrandShopifySalesChannelAppData
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.isBadRequest
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class InternalGetBrandsShopifySalesChannelAppDataBlockingServerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var internalGetBrandsShopifySalesChannelAppDataAction:
        InternalGetBrandsShopifySalesChannelAppDataBlockingServer

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Test
    fun `throw when passing no brand token to rpc`() {
        assertThatThrownBy {
            internalGetBrandsShopifySalesChannelAppDataAction.GetBrandsShopifySalesChannelAppData(
                GetBrandsShopifySalesChannelAppDataRequest(brandTokens = listOf()),
            )
        }.isBadRequest().hasMessageEndingWith("brand tokens required")
    }

    @Test
    fun `throw when passing invalid brand token to rpc`() {
        assertThatThrownBy {
            internalGetBrandsShopifySalesChannelAppDataAction.GetBrandsShopifySalesChannelAppData(
                GetBrandsShopifySalesChannelAppDataRequest(brandTokens = listOf("b_dummy", "r_123")),
            )
        }.isBadRequest().hasMessageEndingWith("there are invalid brand tokens")
    }

    @Test
    fun `return sales channel app data for brands`() {
        val shopifySscBrandPosTester1 = shopifySalesChannelBrandLinkTesterBuilder.get()
            .shopifyStoreId("shopify-test-store1")
            .completeIntegrationOnboarding()
            .buildBrandTester()
        shopifySscBrandPosTester1.togglePushOrderSetting(true)
        val shopifySscBrandPosTester2 = shopifySalesChannelBrandLinkTesterBuilder.get()
            .shopifyStoreId("shopify-test-store2")
            .completeIntegrationOnboarding()
            .buildBrandTester()
        shopifySscBrandPosTester2.togglePushOrderSetting(false)
        val linkingSscBrandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .shopifyStoreId("shopify-test-store3")
            .skipLinking()
            .buildBrandTester()
        shopifyAppLinker.installSalesChannelApp("shopify-test-store3")

        assertThat(
            internalGetBrandsShopifySalesChannelAppDataAction.GetBrandsShopifySalesChannelAppData(
                GetBrandsShopifySalesChannelAppDataRequest(
                    brandTokens = listOf(
                        shopifySscBrandPosTester1.brandToken.id,
                        shopifySscBrandPosTester2.brandToken.id,
                        linkingSscBrandPosTester.brandToken.id,
                        "b_dummy",
                    ),
                ),
            ),
        ).isEqualTo(
            GetBrandsShopifySalesChannelAppDataResponse(
                shopifySalesChannelAppDataForBrands = mapOf(
                    shopifySscBrandPosTester1.brandToken.id to BrandShopifySalesChannelAppData(
                        isIntegratedWithBrandShopifySalesChannelApp = true,
                        hasPushOrdersEnabled = true,
                    ),
                    shopifySscBrandPosTester2.brandToken.id to BrandShopifySalesChannelAppData(
                        isIntegratedWithBrandShopifySalesChannelApp = true,
                        hasPushOrdersEnabled = false,
                    ),
                    linkingSscBrandPosTester.brandToken.id to BrandShopifySalesChannelAppData(
                        isIntegratedWithBrandShopifySalesChannelApp = false,
                        hasPushOrdersEnabled = false,
                    ),
                    "b_dummy" to BrandShopifySalesChannelAppData(
                        isIntegratedWithBrandShopifySalesChannelApp = false,
                        hasPushOrdersEnabled = false,
                    ),
                ),
            ),
        )
    }
}
