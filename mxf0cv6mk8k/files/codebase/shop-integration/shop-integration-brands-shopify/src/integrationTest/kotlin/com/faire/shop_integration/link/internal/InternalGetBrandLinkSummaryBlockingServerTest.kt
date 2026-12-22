package com.faire.shop_integration.link.internal

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.retailers.pos.internal.GetBrandLinkSummaryRequest
import com.faire.shop_integration.BrandLinkSetupStage
import com.faire.shop_integration.BrandLinkSummary
import com.faire.shop_integration.PosLink.PosLinkState.LINKED
import com.faire.shop_integration.PosLink.PosLinkState.UNLINKED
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

/**
 * More extensive testing of the link summary behavior found in
 * [com.faire.shop_integration.faire.brand.GetBrandSummaryActionTest]
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class InternalGetBrandLinkSummaryBlockingServerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var internalGetBrandLinkSummaryBlockingServer: InternalGetBrandLinkSummaryBlockingServer

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Test
    fun `throw when passing no brand token to rpc`() {
        assertThatThrownBy {
            internalGetBrandLinkSummaryBlockingServer.GetBrandLinkSummary(GetBrandLinkSummaryRequest(brandToken = null))
        }.isBadRequest().hasMessageEndingWith("brand token required")
    }

    @Test
    fun `get summary returns correct link states`() {
        val posTester = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()
        with(getBrandLinkSummary(posTester.brandToken)) {
            assertThat(link_ref).isNull()
            assertThat(state).isEqualTo(UNLINKED)
            assertThat(shopifyStoreUrl).isNull()
            assertThat(setupStage).isNull()
        }

        shopifyAppLinker.installSalesChannelApp(posTester.posMerchantId)

        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = posTester.brandToken,
            shopifyStoreId = posTester.posMerchantId,
        )

        with(getBrandLinkSummary(posTester.brandToken)) {
            assertThat(link_ref?.source).isEqualTo(SHOPIFY_SALES_CHANNEL_BRAND)
            assertThat(state).isEqualTo(LINKED)
            assertThat(shopifyStoreUrl).isEqualTo("https://pos-merchant-id.myshopify.com")
            assertThat(setupStage).isEqualTo(BrandLinkSetupStage.COMPLETED)
        }

        posTester.unlinkPos()
        with(getBrandLinkSummary(posTester.brandToken)) {
            assertThat(link_ref).isNull()
            assertThat(state).isEqualTo(UNLINKED)
            assertThat(shopifyStoreUrl).isEqualTo("https://pos-merchant-id.myshopify.com")
            assertThat(setupStage).isNull()
        }
    }

    private fun getBrandLinkSummary(brandToken: Token<BRAND>): BrandLinkSummary =
        internalGetBrandLinkSummaryBlockingServer.GetBrandLinkSummary(
            request = GetBrandLinkSummaryRequest(brandToken = brandToken.id),
        ).summary!!
}
