package com.faire.shop_integration.link.brand

import com.faire.api.isBadRequest
import com.faire.capabilities.FakeCapabilitiesClient
import com.faire.capabilities.TestCapabilitiesModule
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_INBOUND_APPLICATION
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.GlobalTestSessionDataProvider
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.authentication.FaireAuthModule
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.PosIntegrationSource
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.LinkBrandShopifyAppRequest
import com.faire.shop_integration.LinkBrandShopifyAppResponse
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.RetailerPosBrandLinkSettings
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.common.LinkCapability
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.ShopifySalesChannelPosLinkQueries
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerConfig
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import com.faire.syncjobs.configs.DbSyncConfigTable
import com.faire.test.LogLevel
import com.faire.test.RunJobs
import com.faire.test.WithLogLevel
import com.faire.test.shop_integration.PopulateBrandsShopifyDbSyncConfigs
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.clients.shopify.MerchantScopedShopifyClientFactory
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Module
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class LinkBrandToShopifyActionTest {
    @MiskTestModule
    val module = object : Module by Modules.override(TestBrandsShopifyModule()).with(
        object : KAbstractModule() {
            override fun configure() {
                install(FaireAuthModule())
                install(TestCapabilitiesModule)
                bind<SessionDataProvider>().to<GlobalTestSessionDataProvider>()
                bind<TestSessionDataProvider>().to<GlobalTestSessionDataProvider>()
            }
        },
    ) {}

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var populateDbSyncConfigs: PopulateBrandsShopifyDbSyncConfigs

    @Inject
    private lateinit var merchantScopedShopifyClientFactory: MerchantScopedShopifyClientFactory

    @Inject
    private lateinit var brandInboundApplicationLinkFactory: DbBrandInboundApplicationLink.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var capabilitiesClient: FakeCapabilitiesClient

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    private val shopifyStoreId = "fake-shopify-id"
    private val brandToken: Token<BRAND> = "b_mytestbrand".toToken()
    private lateinit var shopifyClient: FakeShopifyClient

    @BeforeEach
    fun setup() {
        testSetupHelper.createBrand(brandToken = brandToken)

        // run jobs in all tests for linking
        jobPublisher.runJobs(true)
        populateDbSyncConfigs.setup()

        shopifyClient = merchantScopedShopifyClientFactory.create(shopifyStoreId)
        shopifyWebhookService.toggleWebhooks(enable = true)
    }

    @Test
    fun `link brand to Shopify sales channel pos link`() {
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)
        transactor.callPrimaryReadOnly { session ->
            val dbPosLink = ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(
                session = session,
                shopifyStoreId = ShopifyStoreId.fromMerchantId(shopifyStoreId),
            )!!
            with(dbPosLink) {
                assertThat(linkState).isEqualTo(PosLinkState.LINKING)
                assertThat(posType).isEqualTo(RetailerPosType.SHOPIFY)
                assertThat(posSource).isEqualTo(PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND)
            }
        }

        val posLinkToken = shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandToken,
            shopifyStoreId = shopifyStoreId,
        )
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .brand(brandToken)
            .skipLinking()
            .buildBrandTester()
        val brandLinkSummary = brandsPosTester.getSummary()
        with(brandLinkSummary) {
            assertThat(state).isEqualTo(PosLinkState.LINKED)
            assertThat(link_ref!!.pos_token).isEqualTo(posLinkToken.id)
            assertThat(link_ref!!.source).isEqualTo(PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND)
            assertThat(link_ref!!.type).isEqualTo(RetailerPosType.SHOPIFY)
            assertThat(link_ref!!.linkedAt).isEqualTo(clock.currentTimeMillis())
            assertThat(settings!!.automatic_sku_matching!!).isTrue()
            assertThat(settings!!.push_orders!!).isTrue()
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findByPosLinkTokenAndBrandToken(
                session = session,
                posLinkToken = posLinkToken,
                brandToken = brandToken,
            )!!

            val userTokens = session.withoutIndexChecking {
                createYawnProjectedCriteria(DbBrandLinkDefaultUserInfoTable) { userInfos ->
                    addEq(userInfos.brandLinkId, dbBrandLink.id)
                    project(userInfos.userToken)
                }.list()
            }

            assertThat(userTokens).containsExactly("u_token".toToken())
            assertThat(dbBrandLink.linkState).isEqualTo(BrandLinkState.LINKED)
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `Cannot link brand if no pos exists`() {
        assertThatThrownBy {
            shopifyAppLinker.linkToShopifySaleChannelApp(
                brandToken = brandToken,
                shopifyStoreId = shopifyStoreId,
            )
        }.isBadRequest("Faire Sales Channel App is not installed.")

        assertThat(TestErrorAppender.takeEntries()).isEmpty()
        assertThat(TestWarningAppender.takeEntries().map { it.message }).contains(
            "No active Shopify sales channel pos link exists. [merchantId=$shopifyStoreId]",
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `Do not relink if the brand is already linked`() {
        val firstLinkAt = clock.currentTimeMillis()
        val nextShopifyJobTime = getNextShopifyJobRunTime()
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)

        val posLinkToken = shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandToken,
            shopifyStoreId = shopifyStoreId,
        )
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .brand(brandToken)
            .skipLinking()
            .buildBrandTester()

        clock.advance(nextShopifyJobTime, TimeUnit.MINUTES)
        val brandLinkSummary = brandsPosTester.getSummary()
        with(brandLinkSummary) {
            assertThat(link_ref!!.pos_token).isEqualTo(posLinkToken.id)
            assertThat(link_ref!!.source).isEqualTo(PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND)
            assertThat(link_ref!!.type).isEqualTo(RetailerPosType.SHOPIFY)
            assertThat(updated_at).isEqualTo(firstLinkAt)
            assertThat(state).isEqualTo(PosLinkState.LINKED)
        }

        clock.advance(nextShopifyJobTime, TimeUnit.MINUTES)
        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandToken,
            shopifyStoreId = shopifyStoreId,
        )
        assertThat(TestInfoAppender.takeEntries().last().message).startsWith(
            "Ignoring link attempt since Brand Link already exists between [merchantId=$shopifyStoreId]",
        )
        val brandLinkSummaryAfterSecondRun = brandsPosTester.getSummary()
        assertThat(brandLinkSummaryAfterSecondRun.updated_at).isEqualTo(firstLinkAt)
    }

    @Test
    fun `Do not link if the brand is already linked to another Shopify store`() {
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)
        shopifyAppLinker.installSalesChannelApp("second_store")
        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandToken,
            shopifyStoreId = shopifyStoreId,
        )
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .brand(brandToken)
            .skipLinking()
            .buildBrandTester()
        val brandLinkSummary = brandsPosTester.getSummary()
        assertThat(brandLinkSummary.state).isEqualTo(PosLinkState.LINKED)

        assertThatThrownBy {
            shopifyAppLinker.linkToShopifySaleChannelApp(
                brandToken = brandToken,
                shopifyStoreId = "second_store",
            )
        }.isBadRequest("The Faire brand is already connected to Faire Shopify integration.")
    }

    @Test
    fun `Do not link if the Shopify store is already linked to another brand`() {
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)
        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandToken,
            shopifyStoreId = shopifyStoreId,
        )

        // relinking the same store works normally (idempotence)
        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandToken,
            shopifyStoreId = shopifyStoreId,
        )

        assertThatThrownBy {
            shopifyAppLinker.linkToShopifySaleChannelApp(
                brandToken = "b_otherbrand".toToken(),
                shopifyStoreId = shopifyStoreId,
            )
        }.isBadRequest("The Shopify Store is already connected to another Faire Brand.")
    }

    @Test
    fun `multiple brands can be linked to a single Shopify account, but only a single active brand link at a time`() {
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)
        val brandsPosTester1 = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()
        val brandsPosTester2 = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()
        val brandsPosTester3 = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()
        // link to brand1
        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandsPosTester1.brandToken,
            shopifyStoreId = shopifyStoreId,
        )
        val posLinkToken = brandsPosTester1.getSummary().link_ref!!.pos_token!!.toToken<RETAILER_POS_LINK>()
        transactor.callPrimaryReadOnly { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken)
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)!!
            assertThat(dbPosLink.linkState).isEqualTo(PosLinkState.LINKED)
            assertThat(dbBrandLink.linkState).isEqualTo(BrandLinkState.LINKED)
            assertThat(dbBrandLink.faire_brand.token).isEqualTo(brandsPosTester1.brandToken)
        }

        // Cannot link to brand2 since brand1 is actively linked.
        assertThatThrownBy {
            shopifyAppLinker.linkToShopifySaleChannelApp(
                brandToken = brandsPosTester2.brandToken,
                shopifyStoreId = shopifyStoreId,
            )
        }.isBadRequest("The Shopify Store is already connected to another Faire Brand.")

        brandsPosTester1.unlinkShopifySalesChannel()

        // connect to brand2
        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandsPosTester2.brandToken,
            shopifyStoreId = shopifyStoreId,
        )
        transactor.callPrimaryReadOnly { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken)
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)!!
            assertThat(dbPosLink.linkState).isEqualTo(PosLinkState.LINKED)
            assertThat(dbBrandLink.linkState).isEqualTo(BrandLinkState.LINKED)
            assertThat(dbBrandLink.faire_brand.token).isEqualTo(brandsPosTester2.brandToken)
        }

        brandsPosTester2.unlinkShopifySalesChannel()

        // connect to brand3
        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandsPosTester3.brandToken,
            shopifyStoreId = shopifyStoreId,
        )
        transactor.callPrimaryReadOnly { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken)
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)!!
            assertThat(dbPosLink.linkState).isEqualTo(PosLinkState.LINKED)
            assertThat(dbBrandLink.linkState).isEqualTo(BrandLinkState.LINKED)
            assertThat(dbBrandLink.faire_brand.token).isEqualTo(brandsPosTester3.brandToken)
        }

        brandsPosTester3.unlinkShopifySalesChannel()

        // reconnect to brand1
        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandsPosTester1.brandToken,
            shopifyStoreId = shopifyStoreId,
        )
        transactor.callPrimaryReadOnly { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken)
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)!!
            assertThat(dbPosLink.linkState).isEqualTo(PosLinkState.LINKED)
            assertThat(dbBrandLink.linkState).isEqualTo(BrandLinkState.LINKED)
            assertThat(dbBrandLink.faire_brand.token).isEqualTo(brandsPosTester1.brandToken)
        }
    }

    @Test
    fun `unlink brand inbound application when brand account is connected`() {
        val applicationToken: Token<BRAND_INBOUND_APPLICATION> = Token.generate()
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()

        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)

        val posLinkId = transactor.callPrimary { session ->
            val dbPosLink = ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(
                session,
                ShopifyStoreId.fromMerchantId(shopifyStoreId),
            )!!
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

        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandsPosTester.brandToken,
            shopifyStoreId = shopifyStoreId,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbPosLink = ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(
                session,
                ShopifyStoreId.fromMerchantId(shopifyStoreId),
            )!!
            assertThat(dbPosLink.id).isEqualTo(posLinkId)

            val dbBrandInboundApplicationLink = BrandInboundApplicationLinkQueries.findLinkedApplicationByPosLinkToken(
                session = session,
                posLinkToken = dbPosLink.token,
            )
            assertThat(dbBrandInboundApplicationLink).isNull()
        }
    }

    @Test
    fun `linking an already linked POS does not change settings`() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()

        brandsPosTester.toggleAutomaticSkuMatching(true)
        brandsPosTester.toggleIncludeInactiveLocationInventorySetting(true)
        brandsPosTester.toggleInventorySyncSetting(true)
        brandsPosTester.togglePushOrderSetting(true)

        val enabledSettings = brandsPosTester.getBrandSettings()
        shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, brandsPosTester.posMerchantId)
        assertThat(brandsPosTester.getBrandSettings()).isEqualTo(enabledSettings)

        brandsPosTester.toggleAutomaticSkuMatching(false)
        brandsPosTester.toggleIncludeInactiveLocationInventorySetting(false)
        brandsPosTester.toggleInventorySyncSetting(false)
        brandsPosTester.togglePushOrderSetting(false)
        brandsPosTester.updateBrandSettings { settings -> settings.copy(outOfStockPolicySync = false) }

        val disabledSettings = brandsPosTester.getBrandSettings()
        shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, brandsPosTester.posMerchantId)
        assertThat(brandsPosTester.getBrandSettings()).isEqualTo(disabledSettings)
    }

    @Test
    fun `check link capabilities for shopify sales channel integration`() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        transactor.callPrimaryReadOnly { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, brandsPosTester.posLinkToken!!)
            assertThat(dbPosLink.getAbilities()).containsExactly(
                LinkCapability.PRODUCT_PULL,
                LinkCapability.PRODUCT_PUSH,
                LinkCapability.INVENTORY_PULL,
                LinkCapability.ORDER_PULL,
                LinkCapability.ALL_ORDERS_ACCESS,
                LinkCapability.ORDER_PUSH,
                LinkCapability.DRAFT_ORDER_PULL,
                LinkCapability.FULFILLMENT_ORDER_PULL,
                LinkCapability.FULFILLMENT_ORDER_PUSH,
                LinkCapability.CUSTOMER_PULL,
                LinkCapability.PUBLICATION_PULL,
                LinkCapability.PUBLICATION_PUSH,
                LinkCapability.METAOBJECT_PULL,
                LinkCapability.METAOBJECT_DEFINITION_PULL,
            )
        }
    }

    @Test
    fun `price sync is enabled when a new brand link is created`() {
        assertThat(createNewBrandLinkAndFetchSettings().pushPrices).isTrue()
    }

    @Test
    fun `out of stock policy sync is enabled when a new brand link is created`() {
        assertThat(createNewBrandLinkAndFetchSettings().outOfStockPolicySync).isTrue()
    }

    @Test
    fun `links brand with PUBLISHED import product preference when setting is on`() {
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)
        transactor.callPrimaryReadOnly { session ->
            val dbPosLink = ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(
                session = session,
                shopifyStoreId = ShopifyStoreId.fromMerchantId(shopifyStoreId),
            )!!
            with(dbPosLink) {
                assertThat(linkState).isEqualTo(PosLinkState.LINKING)
                assertThat(posType).isEqualTo(RetailerPosType.SHOPIFY)
                assertThat(posSource).isEqualTo(PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND)
            }
        }

        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandToken,
            shopifyStoreId = shopifyStoreId,
        )
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .brand(brandToken)
            .skipLinking()
            .buildBrandTester()
        assertThat(brandsPosTester.getBrandSettings().importProductsToFaireAs).isEqualTo(
            BrandCatalogImport.ProductCreationLifecycleState.PUBLISHED,
        )
    }

    @Test
    fun `links brand without import product preference when setting is off`() {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)
        transactor.callPrimaryReadOnly { session ->
            val dbPosLink = ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(
                session = session,
                shopifyStoreId = ShopifyStoreId.fromMerchantId(shopifyStoreId),
            )!!
            with(dbPosLink) {
                assertThat(linkState).isEqualTo(PosLinkState.LINKING)
                assertThat(posType).isEqualTo(RetailerPosType.SHOPIFY)
                assertThat(posSource).isEqualTo(PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND)
            }
        }

        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandToken,
            shopifyStoreId = shopifyStoreId,
        )
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .brand(brandToken)
            .skipLinking()
            .buildBrandTester()
        assertThat(brandsPosTester.getBrandSettings().importProductsToFaireAs).isNull()
    }

    @Test
    @RunJobs
    fun `link-shopify requires VIEW_BRAND_INTEGRATIONS capability`() {
        val session = sessionDataProvider.setBrandUser()
        val testUserToken = session.userToken!!
        val testBrandToken = session.brandToken!!

        testSetupHelper.createBrand(brandToken = testBrandToken)
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)

        // Test 1: Without capability - should get 403
        capabilitiesClient.setUserCapabilities(testUserToken, mutableSetOf())
        val response1 = endpointInvoker.post(
            path = "$API_BRAND_PATH/link-shopify",
            request = LinkBrandShopifyAppRequest(shopifyStoreId = shopifyStoreId),
        )
        assertThat(response1.code).isEqualTo(403)

        // Test 2: With capability - should succeed
        capabilitiesClient.addUserCapability(testUserToken, CapabilityEnum.VIEW_BRAND_INTEGRATIONS)
        val response2 = endpointInvoker.post<LinkBrandShopifyAppResponse>(
            path = "$API_BRAND_PATH/link-shopify",
            request = LinkBrandShopifyAppRequest(shopifyStoreId = shopifyStoreId),
        )
        assertThat(response2?.posLinkToken).isNotNull()
    }

    private fun createNewBrandLinkAndFetchSettings(): RetailerPosBrandLinkSettings {
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)
        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandToken,
            shopifyStoreId = shopifyStoreId,
        )
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .brand(brandToken)
            .skipLinking()
            .buildBrandTester()

        return brandsPosTester.getBrandSettings()
    }

    private fun getNextShopifyJobRunTime(): Long {
        val minute = 1L
        val shopifyProductPullerJobRunInterval = transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbSyncConfigTable) { syncConfigs ->
                addEq(syncConfigs.uniqueIdentifierName, ShopifyProductPullerConfig.uniqueIdentifierName)
                project(syncConfigs.jobRunIntervalSeconds)
            }.uniqueResult()!! / 60L
        }
        return shopifyProductPullerJobRunInterval + minute
    }
}
