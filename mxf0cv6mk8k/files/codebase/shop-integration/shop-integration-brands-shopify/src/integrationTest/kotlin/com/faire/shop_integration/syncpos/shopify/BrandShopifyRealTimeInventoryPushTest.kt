package com.faire.shop_integration.syncpos.shopify

import com.faire.catalogs.products.inventory.FakeBackendCatalogsInventoryStore
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.metrics.FakeMetricsClient
import com.faire.metrics.model.TypedMetric
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.shopify.ShopifyLocation
import com.faire.proto.shopify.ShopifyProduct
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_INVENTORY_PUSH_MARKER_261030
import com.faire.shop_integration.PosLocation
import com.faire.shop_integration.PosLocationInventorySyncMode
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.catalog.sync.AutomaticProductOptionMatchingTestHelper
import com.faire.shop_integration.faire.brand.product_match.PushFaireBrandInventoryForPosOptionsByProductJob
import com.faire.shop_integration.faire.brand.product_match.PushFaireBrandInventoryForPosOptionsByProductJobHandler
import com.faire.shop_integration.faire.brand.product_match.PushFaireBrandInventoryForPosOptionsJob
import com.faire.shop_integration.faire.brand.product_match.PushFaireBrandInventoryForPosOptionsJobHandler
import com.faire.shop_integration.faire.brand.sync.inventory.FaireBrandInventoryPusherConfig
import com.faire.shop_integration.faire.brand.sync.inventory.FaireBrandInventoryPusherJob
import com.faire.shop_integration.faire.brand.sync.inventory.FaireInventoryUpdater
import com.faire.shop_integration.faire.brand.sync.inventory.FaireInventoryUpdater.InventoryPushType.INVENTORY_BULK_UPDATE_EVENT
import com.faire.shop_integration.faire.brand.sync.inventory.FaireInventoryUpdater.InventoryPushType.INVENTORY_PUSHER_TASK
import com.faire.shop_integration.syncpos.common.persistence.DbPosLocation
import com.faire.shop_integration.syncpos.common.persistence.PosLocationQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import com.faire.shop_integration.syncpos.shopify.inventory.ShopifyInventoryByLocationDeleterJob
import com.faire.shop_integration.syncpos.shopify.inventory.ShopifyInventoryLevelPullerJob
import com.faire.syncjobs.timestamp_iterator.TimestampIteratorQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.TestPosSyncEventListener
import com.faire.test.shop_integration.callPrimaryReadOnlyWithoutIndexChecking
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.clients.shopify.ShopifyMerchantDataStores
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import kotlin.with

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class BrandShopifyRealTimeInventoryPushTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var shopifyMerchantDataStores: ShopifyMerchantDataStores

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var metricsClient: FakeMetricsClient

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var backendCatalogsInventoryStore: FakeBackendCatalogsInventoryStore

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var posSyncEventListener: TestPosSyncEventListener

    @Inject
    private lateinit var pushInventoryForPosOptionsJobHandler: PushFaireBrandInventoryForPosOptionsJobHandler

    @Inject
    private lateinit var pushInventoryForPosOptionsByProductJobHandler: PushFaireBrandInventoryForPosOptionsByProductJobHandler

    @Inject
    private lateinit var optionMatchingTestHelper: AutomaticProductOptionMatchingTestHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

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

        shopifyWebhookService.toggleWebhooks(enable = true)

        location1 = shopifyClient.addLocation("1")
        location2 = shopifyClient.addLocation("2")
        location3 = shopifyClient.addLocation("3")

        brandToken = brandsPosTester.brandToken
        clock.advance(1, TimeUnit.HOURS)

        posSyncEventListener.clearTrackedEvents()
    }

    @Test
    fun `exclude inactive locations inventory when setting is off`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 5,
            numberOfOptionPairsPerProduct = 1,
        )
        val location1Id = this.location1.id!!.toString()
        clock.advance(1, TimeUnit.SECONDS)

        // populate fake inventory data to all locations

        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = testProducts.shopifyProducts,
            locationId = this.location1.id!!,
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

        shopifyWebhookService.flushWebhookQueue()

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsAllEntriesOf(
            testProducts.faireProducts.associate { it.options[0].token to 30L },
        )

        // sync only active locations
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    inventorySyncMode = PosLocationInventorySyncMode.ACTIVE_LOCATIONS,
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
        shopifyWebhookService.flushWebhookQueue()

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
        shopifyWebhookService.flushWebhookQueue()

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
        shopifyWebhookService.flushWebhookQueue()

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

        shopifyWebhookService.flushWebhookQueue()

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
            locationId = this.location1.id!!,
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

        shopifyWebhookService.flushWebhookQueue()

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsAllEntriesOf(
            testProducts.faireProducts.associate { it.options.single().token to 6L },
        )
        // 3 jobs were published, one for toggle inventory sync setting, two for bulk update events
        assertThat(jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()).hasSize(3)

        // select location 1 only, updating locations triggers a re-sync all job
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    inventorySyncLocations = listOf(PosLocation(id = this.location1.id!!.toString())),
                    inventorySyncMode = PosLocationInventorySyncMode.SELECTED_LOCATIONS,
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
                    inventorySyncMode = PosLocationInventorySyncMode.SELECTED_LOCATIONS,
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
            locationId = this.location1.id!!,
            amount = 1,
        )
        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = testProducts.shopifyProducts,
            locationId = location2.id!!,
            amount = 2,
        )

        shopifyWebhookService.flushWebhookQueue()

        // select location 1 only, updating locations triggers a re-sync all job
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    inventorySyncLocations = listOf(PosLocation(id = this.location1.id!!.toString())),
                    inventorySyncMode = PosLocationInventorySyncMode.SELECTED_LOCATIONS,
                ),
            ),
        )

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsAllEntriesOf(
            testProducts.faireProducts.associate { it.options.single().token to 1L },
        )
        // 4 jobs were published, one for toggle inventory sync setting, one for inventory locations changes, and two for
        // bulk update events
        assertThat(jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()).hasSize(4)

        // set inventory locations again with no changes.
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    inventorySyncLocations = listOf(PosLocation(id = this.location1.id!!.toString())),
                    inventorySyncMode = PosLocationInventorySyncMode.SELECTED_LOCATIONS,
                ),
            ),
        )
        assertThat(jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()).isEmpty()
        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsAllEntriesOf(
            testProducts.faireProducts.associate { it.options.single().token to 1L },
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
            locationId = this.location1.id!!,
            amount = 10,
        )

        shopifyWebhookService.flushWebhookQueue()

        // Inventory is not pushed to Faire because inventory sync is off
        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsAllEntriesOf(
            testProducts.faireProducts.associate { it.options[0].token to 0L },
        )

        // Re-enable inventory sync, which publishes FaireBrandInventoryPusherJob with syncAll=true
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    inventory_sync = true,
                    inventorySyncMode = PosLocationInventorySyncMode.ALL_LOCATIONS,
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
    fun `pushes correct inventory counts`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 4,
            numberOfOptionPairsPerProduct = 1,
        )
        brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandToken = brandsPosTester.brandToken, numberOfOptions = 1)
        clock.advance(1, TimeUnit.SECONDS)

        val shopifyProducts = testProducts.shopifyProducts

        backendCatalogsInventoryStore.resetUpdateRequestCount()

        // populate fake inventory data
        for ((i, shopifyProduct) in shopifyProducts.withIndex()) {
            for (variant in shopifyProduct.variants) {
                shopifyClient.setInventoryLevel(
                    inventoryItemId = variant.inventoryItemId!!,
                    available = 1000,
                    locationId = this.location1.id!!,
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

        shopifyWebhookService.flushWebhookQueue()

        // Six inventory updates total - 4 for location1 and 2 for location2
        assertThat(backendCatalogsInventoryStore.getUpdateRequestCount()).isEqualTo(6)

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                Pair("po_00000001", 1010),
                Pair("po_00000002", 1000),
                Pair("po_00000003", 1012),
                Pair("po_00000004", 1000),
                Pair("po_00000005", null),
            ),
        )

        // Attempting to push again (w/o any new updates) should be a no-op
        clock.advance(42, TimeUnit.HOURS)

        for ((i, shopifyProduct) in shopifyProducts.withIndex()) {
            for (variant in shopifyProduct.variants) {
                shopifyClient.setInventoryLevel(
                    inventoryItemId = variant.inventoryItemId!!,
                    available = 1000,
                    locationId = this.location1.id!!,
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

        shopifyWebhookService.flushWebhookQueue()

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                Pair("po_00000001", 1010),
                Pair("po_00000002", 1000),
                Pair("po_00000003", 1012),
                Pair("po_00000004", 1000),
                Pair("po_00000005", null),
            ),
        )
    }

    @Test
    fun `webhook triggers push job`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 4,
            numberOfOptionPairsPerProduct = 2,
        )
        brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandToken = brandsPosTester.brandToken, numberOfOptions = 1)
        clock.advance(1, TimeUnit.SECONDS)

        val shopifyProducts = testProducts.shopifyProducts
        assertThat(shopifyWebhookService.flushWebhookQueue(true)).isEqualTo(0)
        clock.advance(1, TimeUnit.HOURS)

        // Verify that inventory connection is pushed immediately
        for ((prodIndex, shopifyProduct) in shopifyProducts.withIndex()) {
            for ((varIndex, variant) in shopifyProduct.variants.withIndex()) {
                shopifyClient.setInventoryLevel(
                    inventoryItemId = variant.inventoryItemId!!,
                    available = 10L * (prodIndex + 1) + varIndex,
                    locationId = this.location1.id!!,
                )
            }
        }

        backendCatalogsInventoryStore.resetUpdateRequestCount()

        assertThat(shopifyClient.peekWebhookQueue()).hasSize(8)
        assertThat(shopifyWebhookService.flushWebhookQueue(true)).isEqualTo(0)
        assertThat(shopifyClient.peekWebhookQueue()).isEmpty()

        // One inventory update per variant should be produced
        assertThat(backendCatalogsInventoryStore.getUpdateRequestCount()).isEqualTo(8)

        assertThat(
            brandFaireInternalClient.getAllAvailableInventoryCounts(brandsPosTester.brandToken),
        ).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                Pair("po_00000001", 10),
                Pair("po_00000003", 20),
                Pair("po_00000005", 30),
                Pair("po_00000007", 40),
                Pair("po_00000002", 11),
                Pair("po_00000004", 21),
                Pair("po_00000006", 31),
                Pair("po_00000008", 41),
                Pair("po_00000009", null),
            ),
        )

        clock.advance(1, TimeUnit.HOURS)

        // Verify that inventory update is pushed immediately
        for ((index, shopifyProduct) in shopifyProducts.withIndex()) {
            shopifyClient.setInventoryLevel(
                inventoryItemId = shopifyProduct.variants[0].inventoryItemId!!,
                available = index + 60L,
                locationId = this.location1.id!!,
            )
        }

        backendCatalogsInventoryStore.resetUpdateRequestCount()

        assertThat(shopifyClient.peekWebhookQueue()).hasSize(4)
        assertThat(shopifyWebhookService.flushWebhookQueue(true)).isEqualTo(0)

        assertThat(backendCatalogsInventoryStore.getUpdateRequestCount()).isEqualTo(4)

        assertThat(
            brandFaireInternalClient.getAllAvailableInventoryCounts(brandsPosTester.brandToken),
        ).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                Pair("po_00000001", 60),
                Pair("po_00000003", 61),
                Pair("po_00000005", 62),
                Pair("po_00000007", 63),
                Pair("po_00000002", 11),
                Pair("po_00000004", 21),
                Pair("po_00000006", 31),
                Pair("po_00000008", 41),
                Pair("po_00000009", null),
            ),
        )

        clock.advance(1, TimeUnit.HOURS)

        // Verify that inventory disconnect is pushed immediately
        shopifyClient.deleteInventoryItemAtLocation(
            inventoryItemId = testProducts.shopifyProducts[0].variants[0].inventoryItemId!!,
            locationId = this.location1.id!!,
        )

        // One webhook should be enqueued, for the disconnected item
        assertThat(shopifyClient.peekWebhookQueue()).hasSize(1)
        assertThat(shopifyWebhookService.flushWebhookQueue(true)).isEqualTo(0)

        assertThat(
            brandFaireInternalClient.getAllAvailableInventoryCounts(brandsPosTester.brandToken),
        ).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                Pair("po_00000001", 0),
                Pair("po_00000003", 61),
                Pair("po_00000005", 62),
                Pair("po_00000007", 63),
                Pair("po_00000002", 11),
                Pair("po_00000004", 21),
                Pair("po_00000006", 31),
                Pair("po_00000008", 41),
                Pair("po_00000009", null),
            ),
        )
    }

    @Test
    fun `webhook push metrics`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 4,
            numberOfOptionPairsPerProduct = 2,
        )
        assertInventoryUpdateDelayMetric(0.0, "inventory_bulk_update_event")

        val shopifyProducts = testProducts.shopifyProducts

        clock.advance(50_000)

        for ((prodIndex, shopifyProduct) in shopifyProducts.withIndex()) {
            for ((varIndex, variant) in shopifyProduct.variants.withIndex()) {
                shopifyClient.setInventoryLevel(
                    inventoryItemId = variant.inventoryItemId!!,
                    available = 10L * (prodIndex + 1) + varIndex,
                    locationId = this.location1.id!!,
                )
            }
        }
        shopifyWebhookService.flushWebhookQueue()
        jobPublisher.publish(
            FaireBrandInventoryPusherJob(
                identifierToken = brandsPosTester.brandToken,
                syncAll = false,
            ),
        )
        clock.advance(10_000)
        metricsClient.resetMetrics()

        jobPublisher.publish(
            FaireBrandInventoryPusherJob(
                identifierToken = brandsPosTester.brandToken,
                syncAll = false,
            ),
        )

        // Inventory was updated 10 s ago
        assertInventoryUpdateDelayMetric(10_000.0, "inventory_pusher_task")

        // Set timestamp iterator so previous inventory updates are not repeated
        transactor.callPrimary { session ->
            val timestampIterator = TimestampIteratorQueries.findByIdentifierTokenAndName(
                session = session,
                token = brandsPosTester.brandToken,
                name = FaireBrandInventoryPusherConfig.uniqueIdentifierName,
            )!!
            timestampIterator.setNextMinTime(clock.currentInstant(), clock.currentInstant())
        }
        clock.advance(10_000)

        // Update half of the variants
        for (shopifyProduct in shopifyProducts) {
            shopifyClient.setInventoryLevel(
                inventoryItemId = shopifyProduct.variants[0].inventoryItemId!!,
                available = 5L,
                locationId = this.location1.id!!,
            )
        }

        shopifyWebhookService.flushWebhookQueue()

        clock.advance(6_000)

        metricsClient.resetMetrics()
        jobPublisher.publish(
            FaireBrandInventoryPusherJob(
                identifierToken = brandsPosTester.brandToken,
                syncAll = false,
            ),
        )

        // Ensure only the newly updated inventory is reflected in the metric
        assertInventoryUpdateDelayMetric(6000.0, "inventory_pusher_task")

        clock.advance(6_000)

        // Enable real-time inventory push
        metricsClient.resetMetrics()

        for ((prodIndex, shopifyProduct) in shopifyProducts.withIndex()) {
            for ((varIndex, variant) in shopifyProduct.variants.withIndex()) {
                shopifyClient.setInventoryLevel(
                    inventoryItemId = variant.inventoryItemId!!,
                    available = 10L * (prodIndex + 1) + varIndex,
                    locationId = this.location1.id!!,
                )
            }
        }

        assertThat(shopifyWebhookService.flushWebhookQueue(true)).isEqualTo(0)

        clock.advance(6_000)

        jobPublisher.publish(
            FaireBrandInventoryPusherJob(
                identifierToken = brandsPosTester.brandToken,
                syncAll = false,
            ),
        )

        // Push should happen instantly after pull
        assertInventoryUpdateDelayMetric(0.0, "inventory_update_event_for_single_product_option")
    }

    @Test
    fun `Push on location deletion`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_INVENTORY_PUSH_MARKER_261030, false)
        jobPublisher.clearJobs<ShopifyInventoryLevelPullerJob>()
        jobPublisher.clearJobs<ShopifyInventoryByLocationDeleterJob>()
        jobPublisher.clearJobs<FaireBrandInventoryPusherJob>()
        jobPublisher.clearJobs<PushFaireBrandInventoryForPosOptionsJob>()

        val deleteLocation = shopifyClient.addLocation("delete_location")

        val shopifyProducts = mutableListOf<ShopifyProduct>()
        val faireProducts = mutableListOf<Product>()
        repeat(4) {
            val (shopifyProduct, faireProduct) = optionMatchingTestHelper.seedMatchedProductPair(
                brandsPosTester = brandsPosTester,
                numberOfVariants = 2,
            )
            shopifyProducts.add(shopifyProduct)
            faireProducts.add(faireProduct)
        }

        clock.advance(1, TimeUnit.SECONDS)

        // seedMatchedProductPair creates each product with 1 variant, then adds the 2nd variant incrementally.
        // For the initial variant (4 products):
        //   - The sku matcher runs once with an empty set of product options by the setup job, and one time
        //     for each product created on the ShopifyProductPullerJob. One event is triggered by the inventory
        //     update in the product puller, the other by the inventory puller triggered by the location update.
        //   - With event replication enabled, the event consumer also fires a ProductMatchedJob per option,
        //     doubling the count to 8 (4 via SKU matcher + 4 via event consumer).
        // For the 2nd variant added incrementally (4 products):
        //   - Each runShopifyProductPullTasks triggers an additional inventory push event and inventory updates.
        //   - Each matchSingle triggers a ProductMatchedJob for the newly matched option.
        flushWebhookQueueAndAssertState(
            internalInventoryUpdateRequestCount = 11,
            productOptionSetSizesForEvents = listOf(0, 0, 0, 0, 0, 0, 0, 0, 0),
            numInventoryPullJobs = 1,
            numInventoryByLocationDeleterJobs = 1,
            numInventoryPushJobsTriggeredByTask = 0,
            numInventoryPushJobsTriggeredByEvent = 9,
            numProductMatchedJobs = 8,
        )
        clock.advance(1, TimeUnit.HOURS)

        val faireOptionToInventory = mutableMapOf<String, Long>()
        for ((prodIndex, shopifyProduct) in shopifyProducts.withIndex()) {
            val faireProduct = faireProducts[prodIndex]

            for ((varIndex, variant) in shopifyProduct.variants.withIndex()) {
                val faireProductOption = faireProduct.options.single { it.name == variant.option1 }

                val availableInventory = 10L * (prodIndex + 1) + varIndex
                shopifyClient.setInventoryLevel(
                    inventoryItemId = variant.inventoryItemId!!,
                    available = availableInventory,
                    locationId = deleteLocation.id!!,
                )

                faireOptionToInventory[faireProductOption.token!!] = availableInventory
            }
        }

        flushWebhookQueueAndAssertState(
            internalInventoryUpdateRequestCount = 8,
            productOptionSetSizesForEvents = MutableList(8) { 1 },
            numInventoryPullJobs = 0,
            numInventoryByLocationDeleterJobs = 0,
            numInventoryPushJobsTriggeredByTask = 0,
            numInventoryPushJobsTriggeredByEvent = 0,
            numProductMatchedJobs = 8,
        )
        clock.advance(1, TimeUnit.HOURS)

        assertThat(
            brandFaireInternalClient.getAllAvailableInventoryCounts(brandsPosTester.brandToken),
        ).containsExactlyInAnyOrderEntriesOf(faireOptionToInventory)

        shopifyClient.deactivateLocation(deleteLocation.id!!, this.location1.id!!)
        // Location deactivation publishes a puller job and deleter job. Both of these should triggered an inventory event,
        // creating one pusher job each, for a total of 2 pusher jobs
        flushWebhookQueueAndAssertState(
            internalInventoryUpdateRequestCount = 8,
            productOptionSetSizesForEvents = listOf(0, 0),
            numInventoryPullJobs = 1,
            numInventoryByLocationDeleterJobs = 1,
            numInventoryPushJobsTriggeredByTask = 0,
            numInventoryPushJobsTriggeredByEvent = 2,
            numProductMatchedJobs = 0,
        )
        clock.advance(1, TimeUnit.HOURS)

        // Deactivated location inventory should be moved to the active location, so verify that total inventory should stay
        // the same
        assertThat(
            brandFaireInternalClient.getAllAvailableInventoryCounts(brandsPosTester.brandToken),
        ).containsExactlyInAnyOrderEntriesOf(faireOptionToInventory)
    }

    @Test
    fun `Verify push job publishing for location deletion and puller jobs`() {
        jobPublisher.publish(ShopifyInventoryLevelPullerJob(brandsPosTester.posLinkToken!!))
        assertThat(jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()).hasSize(1)
        jobPublisher.publish(ShopifyInventoryByLocationDeleterJob(brandsPosTester.posLinkToken!!))
        // Should not publish pusher job when no inventory is deleted
        assertThat(jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()).isEmpty()
    }

    @Test
    fun `real time inventory pusher job is skipped when integration onboarding is not completed`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val shopifyVariant = testProducts.shopifyProducts.single().variants[0]
        val job = transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbPosProductOption = PosProductOptionQueries.singleByExternalId(
                session,
                brandsPosTester.posLinkId!!,
                shopifyVariant.id!!.toString(),
            )
            PushFaireBrandInventoryForPosOptionsJob(
                identifierToken = brandsPosTester.brandLinkToken!!,
                posProductOptionIds = listOf(dbPosProductOption.id),
                triggeredBy = FaireInventoryUpdater.InventoryPushType.PRODUCT_MATCH,
            )
        }

        jobPublisher.clearJobs<PushFaireBrandInventoryForPosOptionsByProductJob>()
        val dispatchRun = pushInventoryForPosOptionsJobHandler.handle(job)
        assertThat(dispatchRun.state).isEqualTo(RunState.DONE)
        val byProductJob = jobPublisher.takePublishedJobs<PushFaireBrandInventoryForPosOptionsByProductJob>().single()

        brandsPosTester.resetIntegrationOnboardingStage()

        val jobRun = pushInventoryForPosOptionsByProductJobHandler.handle(byProductJob)
        with(jobRun) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("Brand hasn't finished integration onboarding flow yet.")
        }
    }

    private fun flushWebhookQueueAndAssertState(
        internalInventoryUpdateRequestCount: Int,
        productOptionSetSizesForEvents: Collection<Int>,
        numInventoryPullJobs: Int,
        numInventoryByLocationDeleterJobs: Int,
        numInventoryPushJobsTriggeredByTask: Int,
        numInventoryPushJobsTriggeredByEvent: Int,
        numProductMatchedJobs: Int,
    ) {
        assertThat(shopifyWebhookService.flushWebhookQueue(true)).isEqualTo(0)
        assertThat(
            backendCatalogsInventoryStore.getUpdateRequestCount(),
        ).isEqualTo(internalInventoryUpdateRequestCount)

        assertThat(jobPublisher.takePublishedJobs<ShopifyInventoryLevelPullerJob>()).hasSize(numInventoryPullJobs)
        assertThat(jobPublisher.takePublishedJobs<ShopifyInventoryByLocationDeleterJob>()).hasSize(
            numInventoryByLocationDeleterJobs,
        )

        val pushJobs = jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()
        assertThat(
            pushJobs.filter { it.triggeredBy == INVENTORY_PUSHER_TASK },
        ).hasSize(numInventoryPushJobsTriggeredByTask)
        assertThat(
            pushJobs.filter { it.triggeredBy == INVENTORY_BULK_UPDATE_EVENT },
        ).hasSize(numInventoryPushJobsTriggeredByEvent)
        // Verify there are no jobs with other triggeredBy values
        assertThat(pushJobs).hasSize(numInventoryPushJobsTriggeredByTask + numInventoryPushJobsTriggeredByEvent)
        assertThat(jobPublisher.takePublishedJobs<PushFaireBrandInventoryForPosOptionsJob>()).hasSize(numProductMatchedJobs)

        assertPosInventoryEventsFired(productOptionSetSizesForEvents)
        backendCatalogsInventoryStore.resetUpdateRequestCount()
        posSyncEventListener.clearTrackedEvents()
    }

    private fun assertPosInventoryEventsFired(
        productOptionSetSizesForEvents: Collection<Int>,
    ) {
        val receivedEventList = posSyncEventListener.getInventoryCountUpdatedEvents(brandsPosTester.posLinkToken!!)
        val receivedEventProductOptionSizes = receivedEventList.map { it?.size }

        assertThat(receivedEventProductOptionSizes).containsExactlyInAnyOrderElementsOf(productOptionSetSizesForEvents)
    }

    private fun assertInventoryUpdateDelayMetric(value: Double, triggeredBy: String) {
        val metric = metricsClient.getMetricsByTypeAndIdentifier(
            TypedMetric.MetricType.DISTRIBUTION,
            "fairesync.inventory.update_propagation_time_ms",
        )?.metric
        assertThat(metric?.value).isEqualTo(value)
        assertThat(metric?.dimensions).contains(entry("inventory_push_type", triggeredBy))
    }
}
