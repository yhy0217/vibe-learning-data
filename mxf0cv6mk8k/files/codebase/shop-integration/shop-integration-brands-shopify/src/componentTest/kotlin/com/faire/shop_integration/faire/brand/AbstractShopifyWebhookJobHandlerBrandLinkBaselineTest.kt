package com.faire.shop_integration.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.shopify.webhook.AbstractShopifyWebhookJob
import com.faire.shop_integration.syncpos.shopify.webhook.AbstractShopifyWebhookJobHandler
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.DecoyBrandLinkSeeder
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_ID
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Injector
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val DECOY_TEST_SHOP_ID = "shopify-second-test-store"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class AbstractShopifyWebhookJobHandlerBrandLinkBaselineTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var injector: Injector

    @Inject
    private lateinit var decoyBrandLinkSeeder: DecoyBrandLinkSeeder

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var ownPosLinkToken: Token<RETAILER_POS_LINK>

    @BeforeEach
    fun setUp() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .completeIntegrationOnboarding()
            .buildBrandTester()
        ownPosLinkToken = brandsPosTester.posLinkToken!!
        decoyBrandLinkSeeder.seedActiveLink(
            brandToken = brandsPosTester.brandToken,
            shopifyStoreId = DECOY_TEST_SHOP_ID,
            updatedAt = clock.currentDateTime().plusHours(1),
        )
    }

    @Test
    fun `a webhook for a store whose link is still linking is done without reaching the handler`() {
        val handler = webhookHandler()

        val jobRun = handler.handle(WebhookJob(ShopifyStoreId.fromMerchantId(DECOY_TEST_SHOP_ID).merchantId))

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(handler.handledPosLinkTokens).isEmpty()
    }

    @Test
    fun `a webhook for a linked store reaches the handler only for that store's pos link`() {
        val handler = webhookHandler()

        val jobRun = handler.handle(WebhookJob(ShopifyStoreId.fromMerchantId(DEFAULT_TEST_SHOP_ID).merchantId))

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(handler.handledPosLinkTokens).containsExactly(ownPosLinkToken)
    }

    private fun webhookHandler(): WebhookJobHandler {
        val handler = WebhookJobHandler()
        injector.injectMembers(handler)
        return handler
    }

    private class WebhookJob(merchantId: String) : AbstractShopifyWebhookJob<String>(merchantId, "event", null)

    @Singleton
    private class WebhookJobHandler @Inject constructor() : AbstractShopifyWebhookJobHandler<WebhookJob>() {
        val handledPosLinkTokens = mutableListOf<Token<RETAILER_POS_LINK>>()

        override fun handleForPosLink(job: WebhookJob): JobRun {
            handledPosLinkTokens.add(linkScoping.posLinkToken)
            return JobRun.done()
        }
    }
}
