package com.faire.shop_integration.link.brand

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.authentication.ExternalServices.SHOPIFY_SALES_CHANNEL_APP
import com.faire.shop_integration.pos.shopify.ShopifyOAuthSource
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.LinkingData
import com.faire.shop_integration.syncpos.PosLinker
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.ShopifySalesChannelPosLinkQueries
import com.faire.shop_integration.syncpos.shopify.webhook.ShopifyWebhooks.Companion.SHOPIFY_APP_UNINSTALL_WEBHOOK
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.clients.shopify.MerchantScopedShopifyClientFactory
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val SHOPIFY_MERCHANT_ID = "fake-shopify-id"
private const val LIVE_SIBLING_ACCESS_TOKEN = "live-sibling-access-token"
private val SHOPIFY_STORE_ID = ShopifyStoreId.fromMerchantId(SHOPIFY_MERCHANT_ID)

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class ShopifyBrandOAuthServiceTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var merchantScopedShopifyClientFactory: MerchantScopedShopifyClientFactory

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var posLinker: PosLinker

    @Inject
    private lateinit var shopifyBrandOAuthService: ShopifyBrandOAuthService

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var brandInboundApplicationLinkFactory: DbBrandInboundApplicationLink.Factory

    private lateinit var shopifyClient: FakeShopifyClient

    @BeforeEach
    fun setUp() {
        jobPublisher.runJobs(true)
        shopifyClient = merchantScopedShopifyClientFactory.create(SHOPIFY_MERCHANT_ID)
        shopifyWebhookService.toggleWebhooks(enable = true)
    }

    @Test
    fun `reinstall relinks the live sibling instead of resurrecting a dead pointer row`() {
        shopifyAppLinker.installSalesChannelApp(SHOPIFY_MERCHANT_ID)
        val pointerPosLinkToken = transactor.callPrimary { session ->
            ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(session, SHOPIFY_STORE_ID)!!.token
        }
        uninstallSalesChannelApp()

        val liveSiblingPosLinkToken = createLiveSiblingPosLink()

        shopifyAppLinker.installSalesChannelApp(SHOPIFY_MERCHANT_ID)

        transactor.callPrimary { session ->
            val dbPointerPosLink = PosLinkQueries.findByToken(session, pointerPosLinkToken, excludeUnlinked = false)
            assertThat(dbPointerPosLink.linkState).isEqualTo(PosLinkState.UNLINKED)

            val dbLiveSiblingPosLink = PosLinkQueries.findByToken(session, liveSiblingPosLinkToken, excludeUnlinked = false)
            assertThat(dbLiveSiblingPosLink.linkState).isEqualTo(PosLinkState.LINKED)

            val dbOnlyActivePosLink = ShopifySalesChannelPosLinkQueries.findActivePosLink(session, SHOPIFY_STORE_ID)!!
            assertThat(dbOnlyActivePosLink.token).isEqualTo(liveSiblingPosLinkToken)
        }
        assertThat(shopifyClient.getAllWebhooks().single().topic).isEqualTo(SHOPIFY_APP_UNINSTALL_WEBHOOK)
    }

    @Test
    fun `reinstall clears an inbound application link left on the dead pointer row`() {
        shopifyAppLinker.installSalesChannelApp(SHOPIFY_MERCHANT_ID)
        val pointerPosLinkToken = transactor.callPrimary { session ->
            val dbPointerPosLink =
                ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(session, SHOPIFY_STORE_ID)!!
            brandInboundApplicationLinkFactory.create(
                session = session,
                dbPosLink = dbPointerPosLink,
                applicationToken = Token.generate(),
            )
            dbPointerPosLink.token
        }
        uninstallSalesChannelApp()
        createLiveSiblingPosLink()

        shopifyAppLinker.installSalesChannelApp(SHOPIFY_MERCHANT_ID)

        transactor.callPrimaryReadOnly { session ->
            val dbBrandInboundApplicationLink = BrandInboundApplicationLinkQueries.findLinkedApplicationByPosLinkToken(
                session = session,
                posLinkToken = pointerPosLinkToken,
            )
            assertThat(dbBrandInboundApplicationLink).isNull()
        }
    }

    @Test
    fun `reinstall with no live sibling relinks the dead pointer row in place`() {
        shopifyAppLinker.installSalesChannelApp(SHOPIFY_MERCHANT_ID)
        val pointerPosLinkId = transactor.callPrimary { session ->
            ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(session, SHOPIFY_STORE_ID)!!.id
        }
        uninstallSalesChannelApp()

        shopifyAppLinker.installSalesChannelApp(SHOPIFY_MERCHANT_ID)

        transactor.callPrimary { session ->
            val dbPointerPosLink = PosLinkQueries.findById(session, pointerPosLinkId)!!
            assertThat(dbPointerPosLink.linkState).isEqualTo(PosLinkState.LINKING)
        }
        assertThat(shopifyClient.getAllWebhooks().single().topic).isEqualTo(SHOPIFY_APP_UNINSTALL_WEBHOOK)
    }

    @Test
    fun `an iOS state is recognised without being consumed and a default state is not`() {
        val iosState = startOAuth(ShopifyOAuthSource.IOS)
        val defaultState = startOAuth(source = null)

        assertThat(shopifyBrandOAuthService.isIosState(SHOPIFY_STORE_ID, iosState)).isTrue()
        assertThat(shopifyBrandOAuthService.isIosState(SHOPIFY_STORE_ID, iosState)).isTrue()
        assertThat(shopifyBrandOAuthService.isIosState(SHOPIFY_STORE_ID, defaultState)).isFalse()
    }

    private fun startOAuth(source: ShopifyOAuthSource?): String {
        return shopifyBrandOAuthService.getShopifySalesChannelOAuthUrl(SHOPIFY_STORE_ID, source).queryParameter("state")!!
    }

    private fun uninstallSalesChannelApp() {
        shopifyClient.triggerUninstallApp(SHOPIFY_SALES_CHANNEL_APP)
        shopifyWebhookService.flushWebhookQueue()
        shopifyClient.unsubscribeAllWebhooks()
    }

    private fun createLiveSiblingPosLink(): Token<RETAILER_POS_LINK> {
        return transactor.callPrimary { session ->
            val dbLiveSiblingPosLink = posLinker.createLink(
                session = session,
                posType = RetailerPosType.SHOPIFY,
                linkingData = LinkingData(
                    source = SHOPIFY_SALES_CHANNEL_BRAND,
                    merchantId = SHOPIFY_MERCHANT_ID,
                    accessToken = LIVE_SIBLING_ACCESS_TOKEN,
                    accessTokenExpiresAt = null,
                    accessRefreshToken = null,
                    abilities = shopifyBrandOAuthService.getDefaultShopifySalesChannelLinkCapabilities(),
                    appInstalledAt = clock.currentInstant(),
                ),
            )
            posLinker.advanceStateFromLinkingToLinked(session, dbLiveSiblingPosLink)
            dbLiveSiblingPosLink.token
        }
    }
}
