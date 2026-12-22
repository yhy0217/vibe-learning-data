package com.faire.shop_integration.link.shopify_sales_channel

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_INBOUND_APPLICATION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.authentication.ExternalServices.SHOPIFY_SALES_CHANNEL_APP
import com.faire.shop_integration.link.brand.BrandInboundApplicationLinkQueries
import com.faire.shop_integration.link.brand.DbBrandInboundApplicationLink
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.common.persistence.DbIntegrationPosLinkPointer
import com.faire.shop_integration.syncpos.common.persistence.IntegrationPosLinkPointerQueries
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
private val SHOPIFY_STORE_ID = ShopifyStoreId.fromMerchantId(SHOPIFY_MERCHANT_ID)

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class InstallShopifySalesChannelAppTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var merchantScopedShopifyClientFactory: MerchantScopedShopifyClientFactory

    @Inject
    private lateinit var brandInboundApplicationLinkFactory: DbBrandInboundApplicationLink.Factory

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    private lateinit var shopifyClient: FakeShopifyClient

    @BeforeEach
    fun setup() {
        jobPublisher.runJobs(true)

        shopifyClient = merchantScopedShopifyClientFactory.create(SHOPIFY_MERCHANT_ID)
        shopifyWebhookService.toggleWebhooks(enable = true)
    }

    @Test
    fun `install App will create a primary pos link`() {
        shopifyAppLinker.installSalesChannelApp(SHOPIFY_MERCHANT_ID)
        transactor.callPrimary { session ->
            val dbPosLink = ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(session, SHOPIFY_STORE_ID)!!
            assertThat(dbPosLink.linkState).isEqualTo(PosLinkState.LINKING)
            val dbPointer = IntegrationPosLinkPointerQueries.findByMerchantIdAndType(
                session = session,
                merchantId = SHOPIFY_MERCHANT_ID,
                integrationType = DbIntegrationPosLinkPointer.IntegrationType.SHOPIFY_BRAND,
            )!!
            assertThat(dbPointer.posLink.token).isEqualTo(dbPosLink.token)
        }
    }

    @Test
    fun `reinstall app won't create duplicated pos link but resubscribe app uninstall webhook`() {
        shopifyAppLinker.installSalesChannelApp(SHOPIFY_MERCHANT_ID)
        assertThat(shopifyClient.getAllWebhooks().single().topic).isEqualTo(SHOPIFY_APP_UNINSTALL_WEBHOOK)

        val posLinkToken = transactor.callPrimary { session ->
            val dbPosLink = ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(session, SHOPIFY_STORE_ID)!!
            assertThat(dbPosLink.linkState).isEqualTo(PosLinkState.LINKING)
            dbPosLink.token
        }
        shopifyClient.triggerUninstallApp(SHOPIFY_SALES_CHANNEL_APP)
        shopifyWebhookService.flushWebhookQueue()
        shopifyClient.unsubscribeAllWebhooks()
        assertThat(shopifyClient.getAllWebhooks()).isEmpty()

        transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken, excludeUnlinked = false)
            assertThat(dbPosLink.linkState).isEqualTo(PosLinkState.UNLINKED)
        }

        shopifyAppLinker.installSalesChannelApp(SHOPIFY_MERCHANT_ID)
        assertThat(shopifyClient.getAllWebhooks().single().topic).isEqualTo(SHOPIFY_APP_UNINSTALL_WEBHOOK)
        transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken, excludeUnlinked = false)
            assertThat(dbPosLink.linkState).isEqualTo(PosLinkState.LINKING)
            val dbPointer = IntegrationPosLinkPointerQueries.findByMerchantIdAndType(
                session = session,
                merchantId = SHOPIFY_MERCHANT_ID,
                integrationType = DbIntegrationPosLinkPointer.IntegrationType.SHOPIFY_BRAND,
            )!!
            assertThat(dbPointer.posLink.token).isEqualTo(dbPosLink.token)
        }
    }

    @Test
    fun `reinstall can update access code when pos link is already in LINKING`() {
        val accessToken1 = shopifyAppLinker.installSalesChannelApp(
            shopifyStoreId = SHOPIFY_MERCHANT_ID,
            accessCode = "accessToken1",
        )
        val posLinkToken = transactor.callPrimary { session ->
            val dbPosLink = ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(session, SHOPIFY_STORE_ID)!!
            assertThat(dbPosLink.linkState).isEqualTo(PosLinkState.LINKING)
            assertThat(dbPosLink.accessTokenOrNull()).isEqualTo(accessToken1)
            dbPosLink.token
        }
        val accessToken2 = shopifyAppLinker.installSalesChannelApp(
            shopifyStoreId = SHOPIFY_MERCHANT_ID,
            accessCode = "accessToken2",
        )
        transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken, excludeUnlinked = false)
            assertThat(dbPosLink.linkState).isEqualTo(PosLinkState.LINKING)
            assertThat(dbPosLink.accessTokenOrNull()).isEqualTo(accessToken2)
        }
    }

    @Test
    fun `installing app with previously linked inbound application unlinks it`() {
        val applicationToken: Token<BRAND_INBOUND_APPLICATION> = Token.generate()
        shopifyAppLinker.installSalesChannelApp(SHOPIFY_MERCHANT_ID)
        val posLinkId = transactor.callPrimary { session ->
            val dbPosLink = ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(session, SHOPIFY_STORE_ID)!!
            brandInboundApplicationLinkFactory.create(
                session = session,
                dbPosLink = dbPosLink,
                applicationToken = applicationToken,
            )
            val dbBrandInboundApplicationLink = BrandInboundApplicationLinkQueries.findLinkedApplicationByPosLinkToken(
                session = session,
                posLinkToken = dbPosLink.token,
            )!!
            with(dbBrandInboundApplicationLink) {
                assertThat(brandInboundApplicationToken).isEqualTo(applicationToken)
                assertThat(posLink.id).isEqualTo(dbPosLink.id)
            }
            dbPosLink.id
        }
        shopifyClient.triggerUninstallApp(SHOPIFY_SALES_CHANNEL_APP)
        shopifyAppLinker.installSalesChannelApp(SHOPIFY_MERCHANT_ID)
        transactor.callPrimaryReadOnly { session ->
            val dbPosLink = ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(session, SHOPIFY_STORE_ID)!!
            assertThat(dbPosLink.id).isEqualTo(posLinkId)

            val dbBrandInboundApplicationLink = BrandInboundApplicationLinkQueries.findLinkedApplicationByPosLinkToken(
                session = session,
                posLinkToken = dbPosLink.token,
            )
            assertThat(dbBrandInboundApplicationLink).isNull()
        }
    }
}
