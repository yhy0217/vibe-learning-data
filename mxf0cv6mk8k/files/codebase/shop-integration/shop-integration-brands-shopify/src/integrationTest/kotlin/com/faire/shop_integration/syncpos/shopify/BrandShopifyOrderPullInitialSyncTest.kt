package com.faire.shop_integration.syncpos.shopify

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.shop_integration.syncpos.shopify.order.ShopifyOrderPullerTask
import com.faire.tasks.TestTaskRunner
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal class BrandShopifyOrderPullInitialSyncTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `if the link is younger than 60 days, any orders older than the link are ignored`() {
        taskRunner.runTask<ShopifyOrderPullerTask>()

        assertThat(shopifyClient.getLastRequestedMinUpdatedAtForGetOrdersRequest()).isEqualTo(clock.currentInstant())
    }

    @Test
    fun `if the link is older than 60 days, orders older than 60 days are ignored`() {
        clock.advance(70, TimeUnit.DAYS)
        taskRunner.runTask<ShopifyOrderPullerTask>()

        assertThat(shopifyClient.getLastRequestedMinUpdatedAtForGetOrdersRequest())
            .isEqualTo(clock.currentInstant().minus(60, ChronoUnit.DAYS))
    }
}
