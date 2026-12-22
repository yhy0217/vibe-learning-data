package com.faire.shop_integration.faire.brand

import com.faire.catalogs.products.deleteProduct
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.settings.SettingsMutator
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.BrandLinkSetupStage.COMPLETED
import com.faire.shop_integration.BrandLinkState
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage.NOT_STARTED
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage.PREFERENCES_SAVED
import com.faire.shop_integration.BrandMatchRequest.BrandMatch.ManualMatchStatus
import com.faire.shop_integration.BrandProductOptionMatchSearchRequest.StateCategory
import com.faire.shop_integration.BrandShopifySettings
import com.faire.shop_integration.CoreShopIntegrationSetting.ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117
import com.faire.shop_integration.FulfillmentSyncPreference
import com.faire.shop_integration.OrderCancellationSyncPreference
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.PosLocationInventorySyncMode
import com.faire.shop_integration.PreorderSignalSource
import com.faire.shop_integration.PreorderSyncSettings
import com.faire.shop_integration.PriceConversionSetting
import com.faire.shop_integration.PriceSyncPreferenceSelection.PRICE_SYNC_PRESERVE_MARGIN_SYNCING
import com.faire.shop_integration.PriceSyncPreferenceSelection.PRICE_SYNC_SOT_ONLY_SYNCING
import com.faire.shop_integration.RetailerPosBrandLinkSettings
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.preorder_sync.PreorderProductSyncMode
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.brands_shopify.PreorderSyncSettingSeeder
import com.faire.test.shop_integration.clients.faire.buildConfiguredFaireProduct
import com.faire.test.shop_integration.clients.shopify.FakeProductsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import com.faire.shop_integration.link.brand.preorder_sync.PreorderSignalSource as DbPreorderSignalSource

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal class GetBrandSummaryActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var productsGraphQLClient: FakeProductsGraphQLClient

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var preorderSyncSettingSeeder: PreorderSyncSettingSeeder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
    }

    @Test
    fun `get summary returns correct default settings`() {
        with(brandsPosTester.getSummary().settings!!) {
            assertThat(push_orders).isTrue()
            assertThat(orderCancellationSyncPreference)
                .isEqualTo(OrderCancellationSyncPreference.FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE)
            assertThat(automatic_sku_matching).isTrue()
            assertThat(inventory_sync).isFalse()
            assertThat(order_tags).containsExactly("Faire", "Wholesale")
            assertThat(deduct_tester_inventory).isFalse()
            assertThat(shopify_settings!!.order_payment).isEqualTo(BrandShopifySettings.OrderPaymentType.PAID)
            assertThat(shopify_settings!!.order_commission).isEqualTo(BrandShopifySettings.OrderCommissionType.AS_NOTE)
            assertThat(shopify_settings!!.order_name).isEqualTo(BrandShopifySettings.OrderNameType.FAIRE_BRAND_ORDER_TOKEN)

            assertThat(retail_price_conversion_setting!!.percentage).isEqualTo(100)
            assertThat(wholesale_price_conversion_setting!!.percentage).isEqualTo(50)
            assertThat(contentSync).isFalse()
            assertThat(priceSyncPreferenceSelection).isEqualTo(PRICE_SYNC_PRESERVE_MARGIN_SYNCING)
        }
    }

    @Test
    fun `get summary returns saved preorder sync settings when the toggle is on`() {
        seedPreorderSyncSettings()
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, true)

        assertThat(brandsPosTester.getSummary().settings!!.preorderSyncSettings).isEqualTo(
            PreorderSyncSettings(
                preorderProductSyncMode = PreorderSyncSettings.PreorderProductSyncMode.SYNC_AS_PREORDER,
                preorderSignalSources = listOf(
                    PreorderSignalSource(
                        source = PreorderSignalSource.Source.TAGS,
                        preorderKeywords = listOf("preorder"),
                    ),
                ),
            ),
        )
    }

    @Test
    fun `get summary leaves out saved preorder sync settings when the toggle is off`() {
        seedPreorderSyncSettings()
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, false)

        assertThat(brandsPosTester.getSummary().settings!!.preorderSyncSettings).isNull()
    }

    @Test
    fun `get summary returns no preorder sync settings when none are saved`() {
        assertThat(brandsPosTester.getSummary().settings!!.preorderSyncSettings).isNull()
    }

    @Test
    fun `get summary maps ongoingPriceSyncBehavior to priceSyncPreferenceSelection`() {
        assertThat(brandsPosTester.getSummary().settings!!.priceSyncPreferenceSelection)
            .isEqualTo(PRICE_SYNC_PRESERVE_MARGIN_SYNCING)

        transactor.callPrimary { session ->
            val dbBrandLink = session.load<DbBrandLink>(brandsPosTester.getBrandLinkId())
            dbBrandLink.updateOngoingPriceSyncBehavior(DbBrandLink.OngoingPriceSyncBehavior.SOT_ONLY_SYNCING)
            session.save(dbBrandLink)
        }

        assertThat(brandsPosTester.getSummary().settings!!.priceSyncPreferenceSelection)
            .isEqualTo(PRICE_SYNC_SOT_ONLY_SYNCING)
    }

    @Test
    fun `get summary returns correct link states`() {
        with(brandsPosTester.getSummary()) {
            assertThat(state).isEqualTo(PosLinkState.LINKED)
            assertThat(brandLinkState).isEqualTo(BrandLinkState.BRAND_LINK_LINKED)
            assertThat(shopifyStoreUrl).isEqualTo("https://pos-merchant-id.myshopify.com")
            assertThat(setupStage).isEqualTo(COMPLETED)
        }

        brandsPosTester.unlinkShopifySalesChannel()
        with(brandsPosTester.getSummary()) {
            assertThat(state).isEqualTo(PosLinkState.UNLINKED)
            assertThat(brandLinkState).isEqualTo(BrandLinkState.BRAND_LINK_UNLINKED)
            assertThat(shopifyStoreUrl).isEqualTo("https://pos-merchant-id.myshopify.com")
            assertThat(setupStage).isNull()
        }
    }

    @Test
    fun `get summary returns correct link states for Shopify sales channel brand`() {
        val newPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()
        with(newPosTester.getSummary()) {
            assertThat(state).isEqualTo(PosLinkState.UNLINKED)
            assertThat(shopifyStoreUrl).isNull()
            assertThat(setupStage).isNull()
        }

        shopifyAppLinker.installSalesChannelApp("shopify-test-store")
        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = newPosTester.brandToken,
            shopifyStoreId = "shopify-test-store",
        )
        with(newPosTester.getSummary()) {
            assertThat(state).isEqualTo(PosLinkState.LINKED)
            assertThat(shopifyStoreUrl).isEqualTo("https://shopify-test-store.myshopify.com")
            assertThat(setupStage).isEqualTo(COMPLETED)
        }
    }

    @Test
    fun `get summary returns correct summary counts`() {
        brandsPosTester.toggleAutomaticProductMatching(false)

        val faireProducts = mutableListOf(createFaireProduct())
        val shopifyProducts = mutableListOf(
            shopifyClient.addProduct(
                ShopifyProduct(
                    status = ShopifyProduct.Status.draft,
                ),
            ),
        )
        repeat(2) {
            val matchingFaireProduct = createFaireProduct()

            val matchingShopifyProduct = shopifyClient.addProduct(
                ShopifyProduct(
                    status = ShopifyProduct.Status.draft,
                    variants = listOf(
                        ShopifyProductVariant(
                            sku = matchingFaireProduct.options.single().brandCode,
                        ),
                    ),
                ),
            )

            faireProducts.add(matchingFaireProduct)
            shopifyProducts.add(matchingShopifyProduct)
        }

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runShopifyProductPullTasks()
        brandsPosTester.runFaireBrandPullTasks()
        assertSummaryCounts(totalCount = 3, unlinkedCount = 3, linkedCount = 0, ignoredCount = 0)

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.toggleAutomaticProductMatching(true)

        assertSummaryCounts(totalCount = 3, unlinkedCount = 1, linkedCount = 2, ignoredCount = 0)

        productsGraphQLClient.deleteProduct(brandsPosTester.posMerchantId, shopifyProducts[1].id!!)
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runShopifyProductPullTasks()
        assertSummaryCounts(totalCount = 3, unlinkedCount = 2, linkedCount = 1, ignoredCount = 0)

        brandsPosTester.matchSingle(
            productOptionToken = faireProducts.first().options.single().token!!.toToken(),
            externalOptionId = null,
            matchStatus = ManualMatchStatus.IGNORED,
        )
        assertSummaryCounts(totalCount = 3, unlinkedCount = 1, linkedCount = 1, ignoredCount = 1)

        clock.advance(1, TimeUnit.DAYS)
        serviceEventFixture.deleteProduct(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProducts.last().token!!.toToken(),
        )
        brandsPosTester.runFaireBrandPullTasks()
        assertSummaryCounts(totalCount = 2, unlinkedCount = 1, linkedCount = 0, ignoredCount = 1)
        assertThat(brandsPosTester.getSummary().shopifyStoreUrl).isEqualTo("https://pos-merchant-id.myshopify.com")
    }

    @Test
    fun `get summary returns correct brand settings`() {
        val brandSettings = RetailerPosBrandLinkSettings(
            push_orders = true,
            orderCancellationSyncPreference = OrderCancellationSyncPreference.FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE,
            fulfillmentSyncPreference = FulfillmentSyncPreference.FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION,
            inventory_sync = true,
            automatic_sku_matching = true,
            pushPrices = true,
            order_tags = listOf("haha", "hihi"),
            deduct_tester_inventory = true,
            priceSyncPreferenceSelection = PRICE_SYNC_PRESERVE_MARGIN_SYNCING,
            defaultCaseSize = 2,
            defaultMinOrderQuantity = 2,
            shopify_settings = BrandShopifySettings(
                order_payment = BrandShopifySettings.OrderPaymentType.AUTHORIZED,
                order_commission = BrandShopifySettings.OrderCommissionType.AS_LINE_ITEM,
                order_name = BrandShopifySettings.OrderNameType.SHOPIFY_ORDER_NUMBER,
                shareShopifyPerformanceDataWithFaire = false,
            ),
            retail_price_conversion_setting = PriceConversionSetting(percentage = 100),
            wholesale_price_conversion_setting = PriceConversionSetting(percentage = 9999),
            inventorySyncMode = PosLocationInventorySyncMode.ALL_LOCATIONS,
            importProductsToFaireAs = BrandCatalogImport.ProductCreationLifecycleState.DRAFT,
            contentSync = false,
            contentSyncFieldSettings = RetailerPosBrandLinkSettings.ContentSyncFieldSettings(
                pushNames = false,
                pushDescriptions = false,
                pushImages = false,
                pushSku = false,
                pushUpc = false,
                pushHarmonizedSystemCode = false,
                pushWeight = false,
                pushCountryOfOrigin = false,
            ),
            sellingMethod = RetailerPosBrandLinkSettings.SellingMethod.UNIT,
            outOfStockPolicySync = false,
        )
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandSettings,
            ),
        )

        val shopifyLocations = shopifyClient.getPageOfLocations(
            previousResponse = null,
            limit = 50,
        ).response.locations

        val summary = brandsPosTester.getSummary()
        with(summary) {
            assertThat(settings!!.copy(inventorySyncLocations = listOf())).isEqualTo(brandSettings)
            assertThat(settings!!.inventorySyncLocations.map { it.id })
                .containsExactlyInAnyOrderElementsOf(shopifyLocations.map { it.id.toString() })
        }
    }

    @Test
    fun `get summary returns a brand's first active date`() {
        val brandToken1 = testSetupHelper.createBrand(firstActiveAt = null)
        val newPosTester1 = shopifySalesChannelBrandLinkTesterBuilder.get()
            .brand(brandToken1)
            .shopifyStoreId("shopify-test-store-1")
            .buildBrandTester()

        assertThat(newPosTester1.getSummary().brandFirstActiveAt).isNull()

        val brandFirstActiveAt = clock.currentDateTime().minusYears(1)
        val brandToken2 = testSetupHelper.createBrand(firstActiveAt = brandFirstActiveAt)
        val newPosTester2 = shopifySalesChannelBrandLinkTesterBuilder.get()
            .brand(brandToken2)
            .shopifyStoreId("shopify-test-store-2")
            .buildBrandTester()

        assertThat(newPosTester2.getSummary().brandFirstActiveAt).isEqualTo(brandFirstActiveAt.millis)
    }

    @Test
    fun `get summary returns a brand's integration onboarding stage`() {
        // When the sales channel app is installed and a brand is connected, the integration onboarding stage should be
        // NOT_STARTED.
        assertThat(brandsPosTester.getSummary().onboardingStage).isEqualTo(NOT_STARTED)

        // When the brand updates their preferences, the integration onboarding stage should be PREFERENCES_SAVED.
        brandsPosTester.toggleAutomaticSkuMatching(true)
        assertThat(brandsPosTester.getSummary().onboardingStage).isEqualTo(PREFERENCES_SAVED)

        // When the brand uninstalls the sales channel app, the integration onboarding stage should not be returned.
        brandsPosTester.unlinkPos()
        assertThat(brandsPosTester.getSummary().onboardingStage).isNull()

        // If the app is reinstalled, the integration onboarding stage should be NOT_STARTED again.
        shopifyAppLinker.installSalesChannelApp(
            shopifyStoreId = brandsPosTester.posMerchantId,
        )
        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandsPosTester.brandToken,
            shopifyStoreId = brandsPosTester.posMerchantId,
        )
        assertThat(brandsPosTester.getSummary().onboardingStage).isEqualTo(NOT_STARTED)
    }

    private fun seedPreorderSyncSettings() {
        transactor.callPrimary { session ->
            preorderSyncSettingSeeder.seed(
                session = session,
                dbBrandLink = session.load(brandsPosTester.getBrandLinkId()),
                mode = PreorderProductSyncMode.SYNC_AS_PREORDER,
                keywordsBySource = mapOf(DbPreorderSignalSource.TAGS to listOf("preorder")),
            )
        }
    }

    private fun createFaireProduct(): Product {
        return productBuilderProvider.buildConfiguredFaireProduct(brandsPosTester.brandToken)
    }

    private fun assertSummaryCounts(
        totalCount: Long,
        linkedCount: Long,
        unlinkedCount: Long,
        ignoredCount: Long,
    ) {
        with(brandsPosTester.getSummary()) {
            assertThat(totalOptions).isEqualTo(totalCount)
            assertThat(totalOptionsByState).isEqualTo(
                mapOf(
                    StateCategory.LINKED.name to linkedCount,
                    StateCategory.UNLINKED.name to unlinkedCount,
                    StateCategory.IGNORED.name to ignoredCount,
                ),
            )
        }
    }
}
