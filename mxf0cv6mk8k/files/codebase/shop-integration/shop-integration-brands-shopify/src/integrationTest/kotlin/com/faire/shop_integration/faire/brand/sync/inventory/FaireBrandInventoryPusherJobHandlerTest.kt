package com.faire.shop_integration.faire.brand.sync.inventory

import com.faire.api.isInstanceOf
import com.faire.catalogs.products.inventory.FakeBackendCatalogsInventoryStore
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRunResultsTracker
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.shopify.ShopifyLocation
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_INVENTORY_PUSH_MARKER_261030
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619
import com.faire.shop_integration.PosLocation
import com.faire.shop_integration.PosLocationInventorySyncMode.ACTIVE_LOCATIONS
import com.faire.shop_integration.PosLocationInventorySyncMode.ALL_LOCATIONS
import com.faire.shop_integration.PosLocationInventorySyncMode.SELECTED_LOCATIONS
import com.faire.shop_integration.RetailerPosBrandLinkSettings
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.syncpos.common.persistence.DbPosLocation
import com.faire.shop_integration.syncpos.common.persistence.InventoryCountQueries
import com.faire.shop_integration.syncpos.common.persistence.PosLocationQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import com.faire.shop_integration.syncpos.shopify.inventory.ShopifyInventoryLevelPullerJob
import com.faire.shop_integration.syncpos.shopify.location.ShopifyLocationPullerJob
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerJob
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.clients.shopify.ShopifyMerchantDataStores
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Module
import com.google.inject.Provider
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import misk.exceptions.BadRequestException
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class FaireBrandInventoryPusherJobHandlerTest {
    val batchSize = 5

    @MiskTestModule
    val module: Module = Modules.override(
        TestBrandsShopifyModule(),
    ).with(
        object : KAbstractModule() {
            @Provides
            @Singleton
            @Named("brandInventoryPusherPageSize")
            fun brandInventoryPusherPageSize(): Int = 500

            @Provides
            @Singleton
            @Named("inventoryUpdateBatchSize")
            fun inventoryUpdateBatchSize(): Int = batchSize
        },
    )

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var backendCatalogsInventoryStore: FakeBackendCatalogsInventoryStore

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var shopifyMerchantDataStores: ShopifyMerchantDataStores

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var jobResultsTracker: JobRunResultsTracker

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandToken: Token<BRAND>

    private lateinit var location1: ShopifyLocation
    private lateinit var location2: ShopifyLocation
    private lateinit var location3: ShopifyLocation

    @BeforeEach
    fun setup() {
        shopifyMerchantDataStores.createDefaultLocationOnInit = false

        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandsPosTester.toggleInventorySyncSetting(syncInventory = true)
        brandsPosTester.toggleAutomaticSkuMatching(automaticSkuMatching = true)

        shopifyWebhookService.toggleWebhooks(enable = true)

        location1 = shopifyClient.addLocation("1")
        location2 = shopifyClient.addLocation("2")
        location3 = shopifyClient.addLocation("3")

        brandToken = brandsPosTester.brandToken
        clock.advance(1, TimeUnit.HOURS)

        // TODO(FD-234190): remove this once we can always run SKU matching before auto product creation
        // disable auto product creation because some tests on this class rely on the automatic SKU matching feature to
        // match products and options, however the automatic product creation also runs and creates new products before
        // they are matched which interferes with the tests.
        settingsMutator.writeSingleValue(
            ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )
    }

    @Test
    fun `doesn't push if user has turned off inventory-sync`() {
        brandsPosTester.toggleInventorySyncSetting(syncInventory = false)

        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        clock.advance(1, TimeUnit.DAYS)
        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = testProducts.shopifyProducts,
            locationId = location1.id!!,
            amount = 16,
        )

        runShopifyInventoryPullJob()
        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken).values.toSet()).containsExactly(null)
    }

    @Test
    fun `pushes correct inventory counts`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 4,
            numberOfOptionPairsPerProduct = 1,
        )
        brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandToken = brandsPosTester.brandToken, numberOfOptions = 1)
        clock.advance(1, TimeUnit.SECONDS)

        val shopifyProducts = testProducts.shopifyProducts

        // populate fake inventory data
        for ((i, shopifyProduct) in shopifyProducts.withIndex()) {
            for (variant in shopifyProduct.variants) {
                shopifyClient.setInventoryLevel(
                    inventoryItemId = variant.inventoryItemId!!,
                    available = 1000,
                    locationId = location1.id!!,
                )

                if (i % 2 == 0) {
                    shopifyClient.setInventoryLevel(
                        inventoryItemId = variant.inventoryItemId!!,
                        available = 10 + i.toLong(),
                        locationId = location2.id!!,
                    )
                }
            }
        }

        backendCatalogsInventoryStore.resetUpdateRequestCount()

        runShopifyInventoryPullJob()

        // 4 inventory updates (one per product) should be produced
        assertThat(backendCatalogsInventoryStore.getUpdateRequestCount()).isEqualTo(4)

        for (shopifyProduct in shopifyProducts) {
            for (variant in shopifyProduct.variants) {
                shopifyClient.setInventoryLevel(
                    inventoryItemId = variant.inventoryItemId!!,
                    available = 34,
                    locationId = location1.id!!,
                )
            }
        }

        val matchedOptionTokens = testProducts.faireProducts.map { it.options.single().token }
        val unmatchedOptionToken = brandFaireInternalClient.getAllProducts(brandToken.id)
            .flatMap { it.options }
            .single { it.token !in matchedOptionTokens }
            .token
        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                Pair(matchedOptionTokens[0], 1010),
                Pair(matchedOptionTokens[1], 1000),
                Pair(matchedOptionTokens[2], 1012),
                Pair(matchedOptionTokens[3], 1000),
                Pair(unmatchedOptionToken, null),
            ),
        )

        // Attempting to push again (w/o any new updates) should be a no-op
        clock.advance(42, TimeUnit.HOURS)
        runBrandInventoryPushJob()
        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                Pair(matchedOptionTokens[0], 1010),
                Pair(matchedOptionTokens[1], 1000),
                Pair(matchedOptionTokens[2], 1012),
                Pair(matchedOptionTokens[3], 1000),
                Pair(unmatchedOptionToken, null),
            ),
        )
    }

    @Test
    fun `batches inventory updates by product, then into groups of inventoryUpdateBatchSize`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 4,
            numberOfOptionPairsPerProduct = 6,
        )
        brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandToken = brandsPosTester.brandToken, numberOfOptions = 1)

        clock.advance(1, TimeUnit.SECONDS)

        val shopifyProducts = testProducts.shopifyProducts

        // populate fake inventory data
        for ((i, shopifyProduct) in shopifyProducts.withIndex()) {
            for (variant in shopifyProduct.variants) {
                shopifyClient.setInventoryLevel(
                    inventoryItemId = variant.inventoryItemId!!,
                    available = 1000,
                    locationId = location1.id!!,
                )

                if (i % 2 == 0) {
                    shopifyClient.setInventoryLevel(
                        inventoryItemId = variant.inventoryItemId!!,
                        available = 10 + i.toLong(),
                        locationId = location2.id!!,
                    )
                }
            }
        }

        backendCatalogsInventoryStore.resetUpdateRequestCount()

        runShopifyInventoryPullJob()

        // One inventory update per product should be produced
        assertThat(backendCatalogsInventoryStore.getUpdateRequestCount()).isEqualTo(8)

        // Populate the inventory counts we expect to see
        val matchedOptionTokens = testProducts.faireProducts.flatMap { p -> p.options.map { it.token!! } }.toSet()
        val unmatchedOptionToken = brandFaireInternalClient.getAllProducts(brandToken.id)
            .flatMap { it.options }
            .single { it.token !in matchedOptionTokens }
            .token!!
        val expectedInventoryCounts = mutableMapOf<String, Long?>(unmatchedOptionToken to null)
        for (i in 0..5) {
            expectedInventoryCounts[testProducts.faireProducts[0].options[i].token!!] = 1010L
            expectedInventoryCounts[testProducts.faireProducts[1].options[i].token!!] = 1000L
            expectedInventoryCounts[testProducts.faireProducts[2].options[i].token!!] = 1012L
            expectedInventoryCounts[testProducts.faireProducts[3].options[i].token!!] = 1000L
        }

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsExactlyInAnyOrderEntriesOf(
            expectedInventoryCounts,
        )
    }

    @Test
    fun `ignores updates from before previous push-pull`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 4,
            numberOfOptionPairsPerProduct = 1,
        )
        brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandToken = brandsPosTester.brandToken, numberOfOptions = 1)

        val firstTime = clock.currentDateTime()

        clock.advance(1, TimeUnit.HOURS)

        // populate fake inventory data
        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = testProducts.shopifyProducts,
            locationId = location1.id!!,
            amount = 16,
        )

        runShopifyInventoryPullJob()

        val matchedOptionTokens = testProducts.faireProducts.map { it.options.single().token }
        val unmatchedOptionToken = brandFaireInternalClient.getAllProducts(brandToken.id)
            .flatMap { it.options }
            .single { it.token !in matchedOptionTokens }
            .token
        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                Pair(matchedOptionTokens[0], 16),
                Pair(matchedOptionTokens[1], 16),
                Pair(matchedOptionTokens[2], 16),
                Pair(matchedOptionTokens[3], 16),
                Pair(unmatchedOptionToken, null),
            ),
        )

        clock.setNow(firstTime)

        // add in inventory updates with an old updatedAt. These shouldn't do anything.
        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = testProducts.shopifyProducts,
            locationId = location1.id!!,
            amount = 34,
        )

        clock.advance(2, TimeUnit.HOURS)

        runShopifyInventoryPullJob()

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                Pair(matchedOptionTokens[0], 16),
                Pair(matchedOptionTokens[1], 16),
                Pair(matchedOptionTokens[2], 16),
                Pair(matchedOptionTokens[3], 16),
                Pair(unmatchedOptionToken, null),
            ),
        )
    }

    @Test
    fun `includes updates from an old timestamp at a new location`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 4,
            numberOfOptionPairsPerProduct = 1,
        )
        brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandToken = brandsPosTester.brandToken, numberOfOptions = 1)

        clock.advance(1, TimeUnit.SECONDS)

        val shopifyProducts = testProducts.shopifyProducts
        val firstTime = clock.currentDateTime()
        val secondTime = firstTime.plusHours(10)
        val thirdTime = firstTime.plusHours(20)

        clock.setNow(secondTime)

        // populate fake inventory data
        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = testProducts.shopifyProducts,
            locationId = location1.id!!,
            amount = 16,
        )

        runShopifyInventoryPullJob()

        clock.setNow(firstTime)

        // add in inventory with an old updatedAt but at a new location.
        // This should do something, updatedAt is per location
        shopifyClient.setInventoryLevel(
            inventoryItemId = shopifyProducts[0].variants[0].inventoryItemId!!,
            available = 15,
            locationId = location3.id!!,
        )

        clock.setNow(thirdTime)

        runShopifyInventoryPullJob()

        val matchedOptionTokens = testProducts.faireProducts.map { it.options.single().token }
        val unmatchedOptionToken = brandFaireInternalClient.getAllProducts(brandToken.id)
            .flatMap { it.options }
            .single { it.token !in matchedOptionTokens }
            .token
        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                Pair(matchedOptionTokens[0], 31), // 15 + 16
                Pair(matchedOptionTokens[1], 16),
                Pair(matchedOptionTokens[2], 16),
                Pair(matchedOptionTokens[3], 16),
                Pair(unmatchedOptionToken, null),
            ),
        )
    }

    @Test
    fun `includes updates from an old timestamp at a very out of date location`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 4,
            numberOfOptionPairsPerProduct = 1,
        )
        brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandToken = brandsPosTester.brandToken, numberOfOptions = 1)

        clock.advance(1, TimeUnit.SECONDS)

        val shopifyProducts = testProducts.shopifyProducts

        // firstTime - Populate fake inventory data
        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = testProducts.shopifyProducts,
            locationId = location1.id!!,
            amount = 16,
        )
        shopifyClient.setInventoryLevel(
            inventoryItemId = shopifyProducts[0].variants[0].inventoryItemId!!,
            available = 10,
            locationId = location2.id!!,
        )

        clock.advance(2, TimeUnit.HOURS)

        runShopifyInventoryPullJob()

        val matchedOptionTokens = testProducts.faireProducts.map { it.options.single().token }
        val unmatchedOptionToken = brandFaireInternalClient.getAllProducts(brandToken.id)
            .flatMap { it.options }
            .single { it.token !in matchedOptionTokens }
            .token
        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                Pair(matchedOptionTokens[0], 26),
                Pair(matchedOptionTokens[1], 16),
                Pair(matchedOptionTokens[2], 16),
                Pair(matchedOptionTokens[3], 16),
                Pair(unmatchedOptionToken, null),
            ),
        )

        // This location hasn't seen anything since `firstTime`, so this update should go through
        shopifyClient.setInventoryLevel(
            inventoryItemId = shopifyProducts[0].variants[0].inventoryItemId!!,
            available = 100,
            locationId = location1.id!!,
        )

        clock.advance(2, TimeUnit.HOURS)

        runShopifyInventoryPullJob()

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                Pair(matchedOptionTokens[0], 110),
                Pair(matchedOptionTokens[1], 16),
                Pair(matchedOptionTokens[2], 16),
                Pair(matchedOptionTokens[3], 16),
                Pair(unmatchedOptionToken, null),
            ),
        )
    }

    @Test
    fun `push inventory when multiple faire options match to single Shopify option`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )

        clock.advance(1, TimeUnit.SECONDS)

        val shopifyProducts = testProducts.shopifyProducts

        // Link multiple faire options with same shopify option
        clock.advance(2, TimeUnit.DAYS)
        val shopifyProduct = shopifyProducts[0]
        val createdProduct = productBuilderProvider.get()
            .setName("Brand New Faire Product")
            .setLifecycleState(PUBLISHED)
            .setUnitMultiplier(1L)
            .setImages(listOf())
            .addProductOption(
                productVariants = listOf(),
                brandCode = shopifyProduct.variants[0].sku,
            ) { lifecycleState = PUBLISHED }
            .build(brandsPosTester.brandToken)
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.matchSingle(
            createdProduct.options[0].token!!.toToken(),
            shopifyProduct.variants[0].id!!.toString(),

            allowCrossProductMatch = true,
        )

        // populate fake inventory data
        shopifyClient.setInventoryLevel(
            inventoryItemId = shopifyProduct.variants[0].inventoryItemId!!,
            available = 1024,
            locationId = location1.id!!,
        )

        runShopifyInventoryPullJob()

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsAllEntriesOf(
            mapOf(
                Pair(testProducts.faireProducts[0].options[0].token, 1024),
                Pair(createdProduct.options[0].token, 1024),
            ),
        )
    }

    @Test
    fun `sync inventory as 0 when it is removed from a location`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 5,
            numberOfOptionPairsPerProduct = 1,
        )

        clock.advance(1, TimeUnit.SECONDS)

        // populate fake inventory data
        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = testProducts.shopifyProducts,
            locationId = location1.id!!,
            amount = 1024,
        )

        runShopifyInventoryPullJob()

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsAllEntriesOf(
            testProducts.faireProducts.associate { it.options[0].token to 1024L },
        )

        // Delete inventory at location 1
        clock.advance(2, TimeUnit.DAYS)
        shopifyClient.deleteLocation(location1.id!!)

        runShopifyLocationPullerJob()
        runBrandInventoryPushJob()

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsAllEntriesOf(
            testProducts.faireProducts.associate { it.options[0].token to 0L },
        )

        clock.advance(1, TimeUnit.DAYS)

        // Add the inventory back to location 2
        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = testProducts.shopifyProducts,
            locationId = location2.id!!,
            amount = 1024,
        )

        runShopifyInventoryPullJob()

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsAllEntriesOf(
            testProducts.faireProducts.associate { it.options[0].token to 1024L },
        )
    }

    @Test
    fun `exclude inactive locations inventory when setting is off`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 5,
            numberOfOptionPairsPerProduct = 1,
        )
        val location1Id = location1.id!!.toString()

        clock.advance(1, TimeUnit.SECONDS)

        // populate fake inventory data to all locations

        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = testProducts.shopifyProducts,
            locationId = location1.id!!,
            amount = 10,
        )

        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = testProducts.shopifyProducts,
            locationId = location2.id!!,
            amount = 10,
        )

        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = testProducts.shopifyProducts,
            locationId = location3.id!!,
            amount = 10,
        )

        runShopifyInventoryPullJob()

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsAllEntriesOf(
            testProducts.faireProducts.associate { it.options[0].token to 30L },
        )

        // sync only active locations
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    inventorySyncMode = ACTIVE_LOCATIONS,
                ),
            ),
        )
        brandsPosTester.toggleIncludeInactiveLocationInventorySetting(false)
        transactor.callPrimary { session ->
            val dbLocations = PosLocationQueries.findAllByPosLinkId(session, brandsPosTester.posLinkId!!)
            dbLocations.single { it.external_id == location1Id }.status = DbPosLocation.Status.INACTIVE
        }

        // trigger inventory updates
        clock.advance(2, TimeUnit.DAYS)

        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = testProducts.shopifyProducts,
            locationId = location3.id!!,
            amount = 10,
        )

        // deactivate location1
        runShopifyInventoryPullJob()

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsAllEntriesOf(
            testProducts.faireProducts.associate { it.options[0].token to 20L },
        )
        transactor.callPrimaryReadOnly { session ->
            val dbLocations = PosLocationQueries.findAllByPosLinkId(session, brandsPosTester.posLinkId!!)
            assertThat(dbLocations.single { it.external_id == location1Id }.status).isEqualTo(DbPosLocation.Status.INACTIVE)
        }

        transactor.callPrimary { session ->
            val dbLocations = PosLocationQueries.findAllByPosLinkId(session, brandsPosTester.posLinkId!!)
            dbLocations[0].status = DbPosLocation.Status.INACTIVE
        }

        // trigger inventory updates
        clock.advance(2, TimeUnit.DAYS)

        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = testProducts.shopifyProducts,
            locationId = location3.id!!,
            amount = 10,
        )

        // deactivate location1
        runShopifyInventoryPullJob()

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsAllEntriesOf(
            testProducts.faireProducts.associate { it.options[0].token to 20L },
        )

        transactor.callPrimary { session ->
            val dbLocations = PosLocationQueries.findAllByPosLinkId(session, brandsPosTester.posLinkId!!)
            dbLocations[0].status = DbPosLocation.Status.INACTIVE
            dbLocations[1].status = DbPosLocation.Status.INACTIVE
            dbLocations[2].status = DbPosLocation.Status.INACTIVE
        }

        // trigger inventory updates
        clock.advance(2, TimeUnit.DAYS)

        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = testProducts.shopifyProducts,
            locationId = location3.id!!,
            amount = 10,
        )

        // deactivate all locations
        runShopifyInventoryPullJob()

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsAllEntriesOf(
            testProducts.faireProducts.associate { it.options[0].token to 0L },
        )

        // reactivate location1
        transactor.callPrimary { session ->
            val dbLocations = PosLocationQueries.findAllByPosLinkId(session, brandsPosTester.posLinkId!!)
            dbLocations.single { it.external_id == location1Id }.status = DbPosLocation.Status.ACTIVE
        }

        // trigger inventory updates
        clock.advance(2, TimeUnit.DAYS)
        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = testProducts.shopifyProducts,
            locationId = location3.id!!,
            amount = 10,
        )

        runShopifyInventoryPullJob()

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsAllEntriesOf(
            testProducts.faireProducts.associate { it.options[0].token to 10L },
        )
        transactor.callPrimaryReadOnly { session ->
            val dbLocations = PosLocationQueries.findAllByPosLinkId(session, brandsPosTester.posLinkId!!)
            assertThat(dbLocations.single { it.external_id == location1Id }.status).isEqualTo(DbPosLocation.Status.ACTIVE)
        }
    }

    @Test
    fun `sync inventory for selected locations only`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 5,
            numberOfOptionPairsPerProduct = 1,
        )

        clock.advance(1, TimeUnit.SECONDS)

        // populate fake inventory data to all locations
        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = testProducts.shopifyProducts,
            locationId = location1.id!!,
            amount = 1,
        )
        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = testProducts.shopifyProducts,
            locationId = location2.id!!,
            amount = 2,
        )
        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = testProducts.shopifyProducts,
            locationId = location3.id!!,
            amount = 3,
        )

        runShopifyInventoryPullJob()

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsAllEntriesOf(
            testProducts.faireProducts.associate { it.options.single().token to 6L },
        )
        // 4 jobs were published, one for toggle inventory sync setting, three for bulk update events
        assertThat(jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()).hasSize(4)

        // select location 1 only, updating locations triggers a re-sync all job
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    inventorySyncLocations = listOf(PosLocation(id = location1.id!!.toString())),
                    inventorySyncMode = SELECTED_LOCATIONS,
                ),
            ),
        )
        assertThat(jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>().single())
            .isEqualTo(FaireBrandInventoryPusherJob(identifierToken = brandsPosTester.brandToken, syncAll = true))

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsAllEntriesOf(
            testProducts.faireProducts.associate { it.options.single().token to 1L },
        )

        // select location 2 and 3, updating locations triggers a re-sync all job
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    inventorySyncLocations = listOf(
                        PosLocation(id = location2.id!!.toString()),
                        PosLocation(id = location3.id!!.toString()),
                    ),
                    inventorySyncMode = SELECTED_LOCATIONS,
                ),
            ),
        )

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsAllEntriesOf(
            testProducts.faireProducts.associate { it.options.single().token to 5L },
        )
        assertThat(jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>().single())
            .isEqualTo(FaireBrandInventoryPusherJob(identifierToken = brandsPosTester.brandToken, syncAll = true))
    }

    @Test
    fun `don't trigger FaireBrandInventoryPusherJob syncAll if inventory locations are not changed`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 5,
            numberOfOptionPairsPerProduct = 1,
        )

        clock.advance(1, TimeUnit.SECONDS)

        // populate fake inventory data to all locations
        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = testProducts.shopifyProducts,
            locationId = location1.id!!,
            amount = 1,
        )
        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = testProducts.shopifyProducts,
            locationId = location2.id!!,
            amount = 2,
        )

        runShopifyInventoryPullJob()

        // select location 1 only, updating locations triggers a re-sync all job
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    inventorySyncLocations = listOf(PosLocation(id = location1.id!!.toString())),
                    inventorySyncMode = SELECTED_LOCATIONS,
                ),
            ),
        )

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsAllEntriesOf(
            testProducts.faireProducts.associate { it.options.single().token to 1L },
        )
        // 5 jobs were published, one for toggle inventory sync setting, one for inventory locations changes, and three for
        // bulk update events
        assertThat(jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()).hasSize(5)

        // set inventory locations again with no changes.
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    inventorySyncLocations = listOf(PosLocation(id = location1.id!!.toString())),
                    inventorySyncMode = SELECTED_LOCATIONS,
                ),
            ),
        )
        assertThat(jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()).isEmpty()
        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsAllEntriesOf(
            testProducts.faireProducts.associate { it.options.single().token to 1L },
        )
    }

    @Test
    fun `error when specifying illegal sync mode, sync location combinations`() {
        assertThatThrownBy {
            brandsPosTester.updateBrandSettings(
                RetailerPosUpdateBrandSettingsRequest(
                    settings = brandsPosTester.getBrandSettings().copy(
                        inventorySyncMode = SELECTED_LOCATIONS,
                    ),
                ),
            )
        }
            .isInstanceOf<BadRequestException>()
            .hasMessage("Must select at least one location")
    }

    @Test
    fun `sync all active locations when inventorySyncLocations is not empty`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 5,
            numberOfOptionPairsPerProduct = 1,
        )
        clock.advance(1, TimeUnit.SECONDS)

        // populate fake inventory data to all locations
        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = testProducts.shopifyProducts,
            locationId = location1.id!!,
            amount = 1,
        )
        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = testProducts.shopifyProducts,
            locationId = location2.id!!,
            amount = 2,
        )
        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = testProducts.shopifyProducts,
            locationId = location3.id!!,
            amount = 4,
        )

        runShopifyInventoryPullJob()

        // deactivate location 3
        shopifyClient.updateLocation(location3.copy(active = false))
        runShopifyLocationPullerJob()

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    inventorySyncMode = ALL_LOCATIONS,
                ),
            ),
        )

        // Ensure that active locations, not selected locations, are synced
        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsAllEntriesOf(
            testProducts.faireProducts.associate { it.options.single().token to 3L },
        )
    }

    @Test
    fun `can push inventory from the past with syncAll=true when inventory sync is switched on`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 5,
            numberOfOptionPairsPerProduct = 1,
        )
        clock.advance(1, TimeUnit.SECONDS)

        // Disable inventory sync so that we can re-enable it and test FaireBrandInventoryPusherJob with syncAll=true
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    inventory_sync = false,
                ),
            ),
        )

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsAllEntriesOf(
            testProducts.faireProducts.associate { it.options[0].token to 0L },
        )

        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = testProducts.shopifyProducts,
            locationId = location1.id!!,
            amount = 10,
        )

        runShopifyInventoryPullJob()

        // Inventory is not pushed to Faire because inventory sync is off
        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsAllEntriesOf(
            testProducts.faireProducts.associate { it.options[0].token to 0L },
        )

        // Re-enable inventory sync, which publishes FaireBrandInventoryPusherJob with syncAll=true
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    inventory_sync = true,
                    inventorySyncMode = ALL_LOCATIONS,
                ),
            ),
        )

        assertThat(jobPublisher.lastPublishedJob<FaireBrandInventoryPusherJob>())
            .isEqualTo(FaireBrandInventoryPusherJob(identifierToken = brandsPosTester.brandToken, syncAll = true))

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsAllEntriesOf(
            testProducts.faireProducts.associate { it.options[0].token to 10L },
        )
    }

    @Test
    fun `publish inventory push job to resync all when switching from all locations to selected locations`() {
        runShopifyLocationPullerJob()

        // Start off with 1 selected location
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    inventorySyncLocations = listOf(PosLocation(id = location1.id!!.toString())),
                    inventorySyncMode = SELECTED_LOCATIONS,
                ),
            ),
        )

        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )

        clock.advance(1, TimeUnit.SECONDS)

        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = testProducts.shopifyProducts,
            locationId = location1.id!!,
            amount = 1,
        )
        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = testProducts.shopifyProducts,
            locationId = location2.id!!,
            amount = 2,
        )

        runShopifyInventoryPullJob()

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsAllEntriesOf(
            testProducts.faireProducts.associate { it.options.single().token to 1L },
        )

        // Update to all locations
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    inventorySyncMode = ALL_LOCATIONS,
                ),
            ),
        )

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsAllEntriesOf(
            testProducts.faireProducts.associate { it.options[0].token to 3L }, // 1 + 2
        )

        // Revert back to selected locations
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    inventorySyncLocations = listOf(PosLocation(id = location1.id!!.toString())),
                    inventorySyncMode = SELECTED_LOCATIONS,
                ),
            ),
        )

        assertThat(jobPublisher.lastPublishedJob<FaireBrandInventoryPusherJob>())
            .isEqualTo(FaireBrandInventoryPusherJob(identifierToken = brandsPosTester.brandToken, syncAll = true))

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsAllEntriesOf(
            testProducts.faireProducts.associate { it.options[0].token to 1L },
        )
    }

    @Test
    fun `push inventory job is skipped when integration onboarding is not completed`() {
        jobResultsTracker.trackResultsFor<FaireBrandInventoryPusherJob>()

        brandsPosTester.resetIntegrationOnboardingStage()

        runBrandInventoryPushJob()

        with(jobResultsTracker.getJobRunResults<FaireBrandInventoryPusherJob>().single()) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("Brand hasn't finished integration onboarding flow yet.")
        }
    }

    @Test
    fun `incremental push job pushes untracked MIRROR_POS option via track_inventory_updated_at cursor`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_INVENTORY_PUSH_MARKER_261030, false)
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619, true)
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val faireOptionToken = testProducts.faireProducts.single().options.single().token!!
        val shopifyVariant = testProducts.shopifyProducts.single().variants.single()
        val shopifyVariantExternalId = shopifyVariant.id!!.toString()

        clock.advance(1, TimeUnit.SECONDS)
        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = testProducts.shopifyProducts,
            locationId = location1.id!!,
            amount = 10,
        )
        runShopifyInventoryPullJob()
        runBrandInventoryPushJob()
        assertThat(backendCatalogsInventoryStore.getAvailableQuantity(faireOptionToken)).isEqualTo(10L)

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    untrackedInventoryHandling = RetailerPosBrandLinkSettings.UntrackedInventoryHandling.MIRROR_POS,
                ),
            ),
        )
        jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()

        shopifyClient.setVariantInventoryTracking(shopifyVariant.inventoryItemId!!, tracked = false)
        jobPublisher.publish(ShopifyProductPullerJob(identifierToken = brandsPosTester.posLinkToken!!, syncAll = false))

        transactor.callPrimary { session ->
            val inventoryCounts = InventoryCountQueries.findByPosProductOptionExternalIds(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                posProductOptionExternalIds = listOf(shopifyVariantExternalId),
            )
            for (inventoryCount in inventoryCounts) {
                session.delete(inventoryCount)
            }
        }

        transactor.callReplicaReadOnly { session ->
            val dbPosProductOption = PosProductOptionQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = shopifyVariantExternalId,
            )
            assertThat(dbPosProductOption.track_inventory).isFalse()
            assertThat(dbPosProductOption.track_inventory_updated_at).isNotNull()
        }

        backendCatalogsInventoryStore.resetUpdateRequestCount()
        runBrandInventoryPushJob()

        assertThat(backendCatalogsInventoryStore.getUpdateRequestCount()).isEqualTo(1)
        assertThat(backendCatalogsInventoryStore.getAvailableQuantity(faireOptionToken)).isNull()
    }

    @Test
    fun `pushes inventory with SHOP_INTEGRATION_SOURCE as change source`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 2,
            numberOfOptionPairsPerProduct = 1,
        )

        clock.advance(1, TimeUnit.SECONDS)

        // populate fake inventory data
        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = testProducts.shopifyProducts,
            locationId = location1.id!!,
            amount = 42,
        )

        runShopifyInventoryPullJob()

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsAllEntriesOf(
            testProducts.faireProducts.associate { it.options.single().token to 42L },
        )

        // Verify that the change source was passed into the request
        assertThat(backendCatalogsInventoryStore.getLastInventoryUpdateChangeSource())
            .isEqualTo(ProductCreationSource.SHOP_INTEGRATION_SOURCE)
    }

    private fun runBrandInventoryPushJob() {
        jobPublisher.publish(
            FaireBrandInventoryPusherJob(
                identifierToken = brandsPosTester.brandToken,
                syncAll = false,
            ),
        )
    }

    // ShopifyInventoryPullJob implicitly leads to FaireBrandInventoryPusherJob being published through events
    private fun runShopifyInventoryPullJob() {
        jobPublisher.publish(
            ShopifyInventoryLevelPullerJob(
                identifierToken = brandsPosTester.posLinkToken!!,
                syncAll = false,
            ),
        )
    }

    private fun runShopifyLocationPullerJob() {
        jobPublisher.publish(
            ShopifyLocationPullerJob(
                identifierToken = brandsPosTester.posLinkToken!!,
                syncAll = false,
            ),
        )
    }
}
