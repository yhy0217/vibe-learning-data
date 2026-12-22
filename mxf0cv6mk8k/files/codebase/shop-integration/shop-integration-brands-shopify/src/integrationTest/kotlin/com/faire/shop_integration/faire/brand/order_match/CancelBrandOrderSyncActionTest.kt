package com.faire.shop_integration.faire.brand.order_match

import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.BrandOrderMatchDetail
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.CREATE_FAILED
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.CREATE_MAYBE_FAILED
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.CREATE_PERSISTED
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.isBadRequestContaining
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal class CancelBrandOrderSyncActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilderProvider:
        Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var brandShopifyOrderMatchTestHelper: BrandShopifyOrderMatchTestHelper

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilderProvider.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `throws error on empty order tokens`() {
        assertThatThrownBy { brandsPosTester.cancelBrandOrderSync() }
            .isBadRequestContaining("brand_order_tokens_map is required")
    }

    @Test
    fun `successfully cancels order sync in FAILED state`() {
        val order = brandShopifyOrderMatchTestHelper.setUpFailedOrderMatchData(brandsPosTester, CREATE_FAILED)

        val matchDetailMap = brandsPosTester.cancelBrandOrderSync(
            order.token!!.toToken<BRAND_ORDER>() to BrandOrderMatchDetail.SyncState.FAILED,
        )
        val orderToken = order.token
        assertThat(matchDetailMap).containsOnlyKeys(orderToken)
        with(matchDetailMap.getValue(orderToken!!)) {
            assertThat(sync_state).isEqualTo(BrandOrderMatchDetail.SyncState.CANCELLED)
        }
    }

    @Test
    fun `gives helpful error when order sync was completed in background but UI had PENDING SyncState`() {
        val order = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester, CREATE_PERSISTED)

        assertThatThrownBy {
            brandsPosTester.cancelBrandOrderSync(
                order.token!!.toToken<BRAND_ORDER>() to BrandOrderMatchDetail.SyncState.PENDING,
            )
        }.isBadRequestContaining(
            "Can't cancel order sync for ${order.token}: " +
                "Order was successfully pushed in the background between page load and now",
        )
    }

    @Test
    fun `gives helpful error when order sync was attempted & maybe failed in background but UI had FAILED SyncState`() {
        val order = brandShopifyOrderMatchTestHelper.setUpFailedOrderMatchData(brandsPosTester, CREATE_MAYBE_FAILED)

        assertThatThrownBy {
            brandsPosTester.cancelBrandOrderSync(
                order.token!!.toToken<BRAND_ORDER>() to BrandOrderMatchDetail.SyncState.FAILED,
            )
        }
            .isBadRequestContaining(
                "Can't cancel order sync for ${order.token}: " +
                    "Order was pushed to shopify between page load and now, still waiting for a response",
            )
    }
}
