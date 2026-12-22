package com.faire.shop_integration.link.shopify_sales_channel

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.shop_integration.BrandLinkSetupStage
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage.NOT_STARTED
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.PosLocation
import com.faire.shop_integration.PosLocationInventorySyncMode.ALL_LOCATIONS
import com.faire.shop_integration.PosLocationInventorySyncMode.SELECTED_LOCATIONS
import com.faire.shop_integration.PosLocationStatus
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState
import com.faire.shop_integration.syncpos.LinkingData
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.PopulateBrandsShopifyDbSyncConfigs
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.MerchantScopedShopifyClientFactory
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class UnlinkFaireBrandFromShopifySalesChannelActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var populateDbSyncConfigs: PopulateBrandsShopifyDbSyncConfigs

    @Inject
    private lateinit var merchantScopedShopifyClientFactory: MerchantScopedShopifyClientFactory

    @Inject
    private lateinit var brandLinkFactory: DbBrandLink.Factory

    @Inject
    private lateinit var posLinkFactory: DbPosLink.Factory

    private val shopifyStoreId = "fake-shopify-id"
    private lateinit var shopifyClient: FakeShopifyClient

    @BeforeEach
    fun setup() {
        // run jobs in all tests for linking
        jobPublisher.runJobs(true)
        populateDbSyncConfigs.setup()

        shopifyClient = merchantScopedShopifyClientFactory.create(shopifyStoreId)
    }

    @Test
    fun `link and unlink Faire brands`() {
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)
        val brandsPosTester1 = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()
        val brandToken1 = brandsPosTester1.brandToken
        val brandsPosTester2 = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()
        val brandToken2 = brandsPosTester2.brandToken
        val brandsPosTester3 = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()
        val brandToken3 = brandsPosTester3.brandToken
        // link to brand1
        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandsPosTester1.brandToken,
            shopifyStoreId = shopifyStoreId,
        )
        enableSyncSettings(brandsPosTester1)
        val posLinkToken = brandsPosTester1.getSummary().link_ref!!.pos_token!!.toToken<RETAILER_POS_LINK>()
        assertSalesChannelIsLinked(
            posLinkToken = posLinkToken,
            brandToken = brandToken1,
        )

        // unlink brand1
        brandsPosTester1.unlinkShopifySalesChannel()
        transactor.callPrimaryReadOnly { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken)
            val dbBrandLink = BrandLinkQueries.findByPosLinkTokenAndBrandToken(session, posLinkToken, brandToken1)!!
            assertLinkStateWasReset(session, dbPosLink, dbBrandLink)
            assertSyncSettingsAreDisabled(session, dbBrandLink)
        }

        // link to brand2
        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandsPosTester2.brandToken,
            shopifyStoreId = shopifyStoreId,
        )
        enableSyncSettings(brandsPosTester2)
        assertSalesChannelIsLinked(
            posLinkToken = posLinkToken,
            brandToken = brandToken2,
        )

        // unlink brand2
        brandsPosTester2.unlinkShopifySalesChannel()
        transactor.callPrimaryReadOnly { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken)
            val dbBrandLink = BrandLinkQueries.findByPosLinkTokenAndBrandToken(session, posLinkToken, brandToken2)!!
            assertLinkStateWasReset(session, dbPosLink, dbBrandLink)
            assertSyncSettingsAreDisabled(session, dbBrandLink)
        }

        // link to brand3
        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandsPosTester3.brandToken,
            shopifyStoreId = shopifyStoreId,
        )
        enableSyncSettings(brandsPosTester3)
        assertSalesChannelIsLinked(
            posLinkToken = posLinkToken,
            brandToken = brandToken3,
        )

        // unlink brand3
        brandsPosTester3.unlinkShopifySalesChannel()
        transactor.callPrimaryReadOnly { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken)
            val dbBrandLink = BrandLinkQueries.findByPosLinkTokenAndBrandToken(session, posLinkToken, brandToken3)!!

            assertLinkStateWasReset(session, dbPosLink, dbBrandLink)
            assertSyncSettingsAreDisabled(session, dbBrandLink)
        }
    }

    @Test
    fun `inventory syncing is reset after unlinking brand`() {
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()
        val brandToken = brandsPosTester.brandToken

        setupShopifySalesChannelWithInventorySyncForSelectedLocations(brandsPosTester)

        val posLinkToken = brandsPosTester.getSummary().link_ref!!.pos_token!!.toToken<RETAILER_POS_LINK>()
        transactor.callPrimaryReadOnly { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken)
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)!!
            assertThat(dbPosLink.linkState).isEqualTo(PosLinkState.LINKED)
            assertThat(dbBrandLink.linkState).isEqualTo(BrandLinkState.LINKED)
            assertThat(dbBrandLink.faire_brand.token).isEqualTo(brandToken)
        }

        // unlink brand
        brandsPosTester.unlinkShopifySalesChannel()
        transactor.callPrimaryReadOnly { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken)
            val dbBrandLink = BrandLinkQueries.findByPosLinkTokenAndBrandToken(session, posLinkToken, brandToken)!!
            assertLinkStateWasReset(session, dbPosLink, dbBrandLink)
            assertSyncSettingsAreDisabled(session, dbBrandLink)
        }
    }

    @Test
    fun `unlink succeeds when brand has multiple active brand_links`() {
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()
        val brandToken = brandsPosTester.brandToken

        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandToken,
            shopifyStoreId = shopifyStoreId,
        )

        val posLinkToken = brandsPosTester.getSummary().link_ref!!.pos_token!!.toToken<RETAILER_POS_LINK>()

        val originalBrandLinkToken = transactor.callPrimaryReadOnly { session ->
            BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)!!.token
        }

        val duplicateBrandLinkToken = transactor.callPrimary { session ->
            val originalPosLink = PosLinkQueries.findByToken(session, posLinkToken)
            val duplicatePosLink = posLinkFactory.create(
                session = session,
                posType = originalPosLink.posType,
                linkingData = LinkingData(
                    source = originalPosLink.posSource,
                    merchantId = originalPosLink.merchantId!!,
                    accessToken = "fake-access-token",
                    accessTokenExpiresAt = null,
                    accessRefreshToken = null,
                    abilities = setOf(),
                    appInstalledAt = null,
                ),
            )
            val dbFaireBrand = FaireBrandQueries.findByToken(session, brandToken)
            val duplicateBrandLink = brandLinkFactory.create(
                session = session,
                dbPosLink = duplicatePosLink,
                dbFaireBrand = dbFaireBrand,
                importProductsToFaireAsPublished = false,
            )
            duplicateBrandLink.token
        }

        transactor.callPrimaryReadOnly { session ->
            val activeBrandLinks = BrandLinkQueries.findAllActiveByBrandToken(session, brandToken)
            assertThat(activeBrandLinks).hasSize(2)
        }

        brandsPosTester.unlinkShopifySalesChannel()

        transactor.callPrimaryReadOnly { session ->
            val activeBrandLinks = BrandLinkQueries.findAllActiveByBrandToken(session, brandToken)
            assertThat(activeBrandLinks).isEmpty()

            val originalBrandLink = BrandLinkQueries.findByToken(session, originalBrandLinkToken)
            assertThat(originalBrandLink.linkState).isEqualTo(BrandLinkState.UNLINKED)

            val duplicateBrandLink = BrandLinkQueries.findByToken(session, duplicateBrandLinkToken)
            assertThat(duplicateBrandLink.linkState).isEqualTo(BrandLinkState.UNLINKED)
        }

        assertThat(
            TestInfoAppender.takeLastMessagesContaining("active brand_links during disconnect"),
        ).isNotNull()
    }

    private fun setupShopifySalesChannelWithInventorySyncForSelectedLocations(brandsPosTester: BrandsPosTester) {
        val newLocation = shopifyClient.addLocation("location 1")

        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandsPosTester.brandToken,
            shopifyStoreId = shopifyStoreId,
        )

        brandsPosTester.toggleInventorySyncSetting(true)

        val settings = brandsPosTester.getBrandSettings()
        with(brandsPosTester.getBrandSettings()) {
            assertThat(inventorySyncMode).isEqualTo(ALL_LOCATIONS)
        }

        val settingsToAddLocation = settings.copy(
            inventorySyncLocations = listOf(PosLocation(newLocation.id.toString())),
            inventorySyncMode = SELECTED_LOCATIONS,
        )
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(settings = settingsToAddLocation),
        )

        with(brandsPosTester.getBrandSettings()) {
            assertThat(inventorySyncMode).isEqualTo(SELECTED_LOCATIONS)
            assertThat(inventorySyncLocations).containsExactly(
                PosLocation(
                    id = newLocation.id.toString(),
                    name = newLocation.name,
                    status = PosLocationStatus.ACTIVE,
                    isFulfillmentService = false,
                ),
            )
        }
    }

    private fun enableSyncSettings(brandsPosTester: BrandsPosTester) {
        brandsPosTester.toggleInventorySyncSetting(true)
        brandsPosTester.enableAllContentSyncFields()
    }

    private fun assertSalesChannelIsLinked(
        posLinkToken: Token<RETAILER_POS_LINK>,
        brandToken: Token<BRAND>,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken)
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)!!
            assertThat(dbPosLink.linkState).isEqualTo(PosLinkState.LINKED)
            with(dbBrandLink) {
                assertThat(linkState).isEqualTo(BrandLinkState.LINKED)
                assertThat(faire_brand.token).isEqualTo(brandToken)
                assertThat(contentSyncEnabled).isTrue()
                assertThat(pushPrices).isTrue()
                assertThat(inventory_sync_enabled).isTrue()
            }
        }
    }

    private fun assertLinkStateWasReset(session: ReadSession, dbPosLink: DbPosLink, dbBrandLink: DbBrandLink) {
        with(dbPosLink) {
            assertThat(linkState).isEqualTo(PosLinkState.LINKING)
            assertThat(linkedAt).isNull()
        }

        with(dbBrandLink) {
            assertThat(linkState).isEqualTo(BrandLinkState.UNLINKED)
            assertThat(setupStage).isEqualTo(BrandLinkSetupStage.READY_TO_START)
            assertThat(integrationOnboardingStage).isEqualTo(NOT_STARTED)
        }
    }

    private fun assertSyncSettingsAreDisabled(session: ReadSession, dbBrandLink: DbBrandLink) {
        assertThat(
            TestInfoAppender.takeLastMessagesContaining(
                "Unlink brand link for Faire brand [token = ${dbBrandLink.faire_brand.token}]",
            ),
        ).isNotNull()

        with(dbBrandLink) {
            // assert inventory sync is disabled
            assertThat(inventory_sync_enabled).isFalse()
            assertThat(inventorySyncMode).isEqualTo(ALL_LOCATIONS)

            // assert price sync is disabled
            assertThat(pushPrices).isFalse()
            assertThat(pushPricesEnabledAt).isNull()

            // assert content sync is disabled
            assertThat(contentSyncEnabled).isFalse()
            assertThat(pushNames).isFalse()
            assertThat(pushDescriptions).isFalse()
            assertThat(pushImages).isFalse()
            assertThat(pushNamesEnabledAt).isNull()
            assertThat(pushDescriptionsEnabledAt).isNull()
            assertThat(pushImagesEnabledAt).isNull()
        }
    }
}
