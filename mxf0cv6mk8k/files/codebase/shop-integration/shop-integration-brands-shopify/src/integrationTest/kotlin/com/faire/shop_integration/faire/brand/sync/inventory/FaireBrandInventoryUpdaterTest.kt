package com.faire.shop_integration.faire.brand.sync.inventory

import com.faire.catalogs.products.inventory.FakeBackendCatalogsInventoryStore
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_INVENTORY_PUSH_MARKER_261030
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_CREATION_WITH_STARTING_INVENTORY_261020
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619
import com.faire.shop_integration.RetailerPosBrandLinkSettings
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.sync.inventory.FaireBrandInventoryPusherJob
import com.faire.shop_integration.faire.brand.sync.inventory.FaireInventoryUpdater.InventoryPushType.INVENTORY_PUSHER_TASK
import com.faire.shop_integration.link.brand.UntrackedInventoryHandling
import com.faire.shop_integration.persistence.ShopIntegrationDatabase
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.InventoryCountQueries
import com.faire.shop_integration.syncpos.common.persistence.InventoryCountQueries.PusherPaginationCursor
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import com.faire.shop_integration.syncpos.shopify.inventory.ShopifyInventoryLevelPullerJob
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerJob
import com.faire.shop_integration.util.toJavaInstant
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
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
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class FaireBrandInventoryUpdaterTest {

    @MiskTestModule
    val module: Module = Modules.override(
        TestBrandsShopifyModule(),
    ).with(
        object : KAbstractModule() {
            @Provides
            @Singleton
            @Named("inventoryUpdateBatchSize")
            fun inventoryUpdateBatchSize(): Int = 100

            // Small page size to force multi-page pagination with the few records used in tests.
            @Provides
            @Singleton
            @Named("brandInventoryPusherPageSize")
            fun brandInventoryPusherPageSize(): Int = 2
        },
    )

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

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
    private lateinit var brandLinkScoping: BrandLinkScoping

    @Inject
    private lateinit var faireInventoryUpdater: FaireInventoryUpdater

    @Inject
    private lateinit var backendCatalogsInventoryStore: FakeBackendCatalogsInventoryStore

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shopIntegrationDatabaseProvider: Provider<ShopIntegrationDatabase>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        shopifyMerchantDataStores.createDefaultLocationOnInit = false
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandsPosTester.toggleInventorySyncSetting(syncInventory = true)
        brandsPosTester.toggleAutomaticSkuMatching(automaticSkuMatching = true)
        shopifyWebhookService.toggleWebhooks(enable = true)
    }

    @Test
    fun `does not push when inventory sync is disabled for the brand link`() {
        givenMatchedVariantWithInventory()
        brandsPosTester.toggleInventorySyncSetting(syncInventory = false)

        backendCatalogsInventoryStore.resetUpdateRequestCount()
        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updateAfterPaginated(after = null, triggeredBy = INVENTORY_PUSHER_TASK)
        }

        assertThat(backendCatalogsInventoryStore.getUpdateRequestCount()).isEqualTo(0)
    }

    @Test
    fun `pushes the same quantity to every faire option matched to a single Shopify option`() {
        val fixture = givenMatchedVariantWithInventory(available = 1024)

        val secondFaireProduct = productBuilderProvider.get()
            .setName("Second Faire Product")
            .setLifecycleState(PUBLISHED)
            .setUnitMultiplier(1L)
            .setImages(listOf())
            .addProductOption(productVariants = listOf(), brandCode = "second-option") { lifecycleState = PUBLISHED }
            .build(brandsPosTester.brandToken)
        val secondFaireOptionToken = secondFaireProduct.options[0].token!!
        brandsPosTester.matchSingle(secondFaireOptionToken.toToken(), fixture.shopifyVariantExternalId, releaseConflictingMatches = true)

        backendCatalogsInventoryStore.resetUpdateRequestCount()
        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updatePosProductOptionIds(listOf(fixture.posProductOptionId), INVENTORY_PUSHER_TASK)
        }

        assertThat(backendCatalogsInventoryStore.getAvailableQuantity(fixture.faireOptionToken)).isEqualTo(1024L)
        assertThat(backendCatalogsInventoryStore.getAvailableQuantity(secondFaireOptionToken)).isEqualTo(1024L)
    }

    @Test
    fun `pushes the quantity through the original path when starting inventory creation is off`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PRODUCT_CREATION_WITH_STARTING_INVENTORY_261020, false)
        val fixture = givenMatchedVariantWithInventory(available = 7)

        backendCatalogsInventoryStore.resetUpdateRequestCount()
        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updatePosProductOptionIds(listOf(fixture.posProductOptionId), INVENTORY_PUSHER_TASK)
        }

        assertThat(backendCatalogsInventoryStore.getAvailableQuantity(fixture.faireOptionToken)).isEqualTo(7L)
    }

    @Test
    fun `does nothing when the pos product option has no inventory counts yet`() {
        shopifyClient.addLocation("1")
        val shopifyProduct = shopifyClient.addProduct(populateInventoryItems = false)
        val shopifyVariant = shopifyProduct.variants[0]
        brandsPosTester.runShopifyProductPullTasks()
        val posProductOptionId = findPosProductOptionId(shopifyVariant.id!!.toString())

        backendCatalogsInventoryStore.resetUpdateRequestCount()
        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updatePosProductOptionIds(listOf(posProductOptionId), INVENTORY_PUSHER_TASK)
        }

        assertThat(backendCatalogsInventoryStore.getUpdateRequestCount()).isEqualTo(0)
    }

    @Test
    fun `onTimestampDrained is not called mid-run when all pages share the same updatedAt`() {
        // 5 records, all at the same timestamp, with page size 2 → 3 pages.
        // onTimestampDrained must not fire until after the final page is exhausted.
        val location = shopifyClient.addLocation("1")
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 5,
            numberOfOptionPairsPerProduct = 1,
        )

        clock.advance(1, TimeUnit.SECONDS)

        for (shopifyProduct in testProducts.shopifyProducts) {
            for (variant in shopifyProduct.variants) {
                shopifyClient.setInventoryLevel(
                    inventoryItemId = variant.inventoryItemId!!,
                    available = 10,
                    locationId = location.id!!,
                )
            }
        }

        // Pull inventory to create 5 DbInventoryCount records all sharing the same updatedAt.
        jobPublisher.publish(
            ShopifyInventoryLevelPullerJob(
                identifierToken = brandsPosTester.posLinkToken!!,
                syncAll = false,
            ),
        )

        val expectedTimestamp = allRecordTimestamps().max()

        val timestampDrainedInvocations = mutableListOf<DateTime>()
        var pageCount = 0

        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updateAfterPaginated(
                after = null,
                triggeredBy = INVENTORY_PUSHER_TASK,
                onPagePushed = { pageCount++ },
                onTimestampDrained = { maxUpdatedAt -> timestampDrainedInvocations.add(maxUpdatedAt) },
            )
        }

        // 5 records / page size 2 = 3 pages.
        assertThat(pageCount).isEqualTo(3)

        // All 5 records share the same updatedAt, so onTimestampDrained must fire exactly once
        // at the end with that shared timestamp — not after pages 1 or 2.
        assertThat(timestampDrainedInvocations).containsExactly(expectedTimestamp)
    }

    @Test
    fun `onTimestampDrained fires once per distinct updatedAt group`() {
        // Records at T (4 records, 2 pages) followed by records at T+1h (2 records, 1 page).
        // onTimestampDrained should fire once for T (when the T+1h page is fetched)
        // and once for T+1h (at the end).
        val location = shopifyClient.addLocation("1")
        val firstBatch = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 4,
            numberOfOptionPairsPerProduct = 1,
        )

        clock.advance(1, TimeUnit.SECONDS)

        for (shopifyProduct in firstBatch.shopifyProducts) {
            for (variant in shopifyProduct.variants) {
                shopifyClient.setInventoryLevel(
                    inventoryItemId = variant.inventoryItemId!!,
                    available = 10,
                    locationId = location.id!!,
                )
            }
        }

        jobPublisher.publish(
            ShopifyInventoryLevelPullerJob(
                identifierToken = brandsPosTester.posLinkToken!!,
                syncAll = false,
            ),
        )

        val firstTimestamp = allRecordTimestamps().max()

        clock.advance(1, TimeUnit.HOURS)

        val secondBatch = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 2,
            numberOfOptionPairsPerProduct = 1,
        )

        clock.advance(1, TimeUnit.SECONDS)

        for (shopifyProduct in secondBatch.shopifyProducts) {
            for (variant in shopifyProduct.variants) {
                shopifyClient.setInventoryLevel(
                    inventoryItemId = variant.inventoryItemId!!,
                    available = 20,
                    locationId = location.id!!,
                )
            }
        }

        jobPublisher.publish(
            ShopifyInventoryLevelPullerJob(
                identifierToken = brandsPosTester.posLinkToken!!,
                syncAll = false,
            ),
        )

        val secondTimestamp = allRecordTimestamps(updatedAfter = Instant.ofEpochMilli(firstTimestamp.millis)).max()

        val timestampDrainedInvocations = mutableListOf<DateTime>()

        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updateAfterPaginated(
                after = null,
                triggeredBy = INVENTORY_PUSHER_TASK,
                onTimestampDrained = { maxUpdatedAt -> timestampDrainedInvocations.add(maxUpdatedAt) },
            )
        }

        assertThat(timestampDrainedInvocations).containsExactly(firstTimestamp, secondTimestamp)
    }

    @Test
    fun `MIRROR_POS untracked option pushes untracked available inventory`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619, true)
        val fixture = givenMatchedVariantWithInventory()

        setUntrackedInventoryHandling(UntrackedInventoryHandling.MIRROR_POS)
        setTrackInventory(fixture, trackInventory = false)

        backendCatalogsInventoryStore.resetUpdateRequestCount()
        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updateAfterPaginated(after = null, triggeredBy = INVENTORY_PUSHER_TASK)
        }

        assertPushedAsUntracked(fixture.faireOptionToken)
    }

    @Test
    fun `null untracked handling with flag on excludes untracked option from push`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619, true)
        val fixture = givenMatchedVariantWithInventory()

        setUntrackedInventoryHandling(null)
        setTrackInventory(fixture, trackInventory = false)

        backendCatalogsInventoryStore.setAvailableQuantity(fixture.faireOptionToken, 99L)
        backendCatalogsInventoryStore.resetUpdateRequestCount()
        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updateAfterPaginated(after = null, triggeredBy = INVENTORY_PUSHER_TASK)
        }

        assertNothingPushed(fixture.faireOptionToken, expectedQuantity = 99L)
    }

    @Test
    fun `MIRROR_POS untracked option with active inventory count is pushed on specific push`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619, true)
        val fixture = givenMatchedVariantWithInventory()

        setUntrackedInventoryHandling(UntrackedInventoryHandling.MIRROR_POS)
        setTrackInventory(fixture, trackInventory = false)

        backendCatalogsInventoryStore.resetUpdateRequestCount()
        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updatePosProductOptionIds(listOf(fixture.posProductOptionId), INVENTORY_PUSHER_TASK)
        }

        assertPushedAsUntracked(fixture.faireOptionToken)
    }

    @Test
    fun `tracked option with only deleted inventory count pushes zero on specific push`() {
        val fixture = givenMatchedVariantWithInventory()

        softDeleteInventoryCounts(fixture)

        backendCatalogsInventoryStore.setAvailableQuantity(fixture.faireOptionToken, 99L)
        backendCatalogsInventoryStore.resetUpdateRequestCount()
        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updatePosProductOptionIds(listOf(fixture.posProductOptionId), INVENTORY_PUSHER_TASK)
        }

        assertThat(backendCatalogsInventoryStore.getUpdateRequestCount()).isEqualTo(1)
        assertThat(backendCatalogsInventoryStore.getAvailableQuantity(fixture.faireOptionToken)).isEqualTo(0L)
    }

    @Test
    fun `paginated run processes deleted-only window and drains timestamp`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_INVENTORY_PUSH_MARKER_261030, false)
        val fixture = givenMatchedVariantWithInventory()
        val afterInstant = allRecordTimestamps().max().plusSeconds(1).toJavaInstant()

        clock.advance(1, TimeUnit.SECONDS)
        softDeleteInventoryCounts(fixture)

        val timestampDrainedInvocations = mutableListOf<DateTime>()
        backendCatalogsInventoryStore.setAvailableQuantity(fixture.faireOptionToken, 99L)
        backendCatalogsInventoryStore.resetUpdateRequestCount()
        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updateAfterPaginated(
                after = afterInstant,
                triggeredBy = INVENTORY_PUSHER_TASK,
                onTimestampDrained = { maxUpdatedAt -> timestampDrainedInvocations.add(maxUpdatedAt) },
            )
        }

        assertThat(backendCatalogsInventoryStore.getUpdateRequestCount()).isEqualTo(1)
        assertThat(backendCatalogsInventoryStore.getAvailableQuantity(fixture.faireOptionToken)).isEqualTo(0L)
        assertThat(timestampDrainedInvocations).hasSize(1)
    }

    @Test
    fun `tracked to untracked to tracked pushes untracked then real quantity`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619, true)
        val fixture = givenMatchedVariantWithInventory()

        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updateAfterPaginated(after = null, triggeredBy = INVENTORY_PUSHER_TASK)
        }
        assertThat(backendCatalogsInventoryStore.getAvailableQuantity(fixture.faireOptionToken)).isEqualTo(10L)

        setUntrackedInventoryHandling(UntrackedInventoryHandling.MIRROR_POS)
        setTrackInventory(fixture, trackInventory = false)

        backendCatalogsInventoryStore.resetUpdateRequestCount()
        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updatePosProductOptionIds(listOf(fixture.posProductOptionId), INVENTORY_PUSHER_TASK)
        }
        assertPushedAsUntracked(fixture.faireOptionToken)

        setTrackInventory(fixture, trackInventory = true)

        backendCatalogsInventoryStore.resetUpdateRequestCount()
        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updatePosProductOptionIds(listOf(fixture.posProductOptionId), INVENTORY_PUSHER_TASK)
        }

        assertThat(backendCatalogsInventoryStore.getUpdateRequestCount()).isEqualTo(1)
        assertThat(backendCatalogsInventoryStore.getAvailableQuantity(fixture.faireOptionToken)).isEqualTo(10L)
    }

    @Test
    fun `MIRROR_POS untracked option with zero stock everywhere pushes untracked`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619, true)
        val fixture = givenMatchedVariantWithInventory(available = 0)

        setUntrackedInventoryHandling(UntrackedInventoryHandling.MIRROR_POS)
        setTrackInventory(fixture, trackInventory = false)

        backendCatalogsInventoryStore.resetUpdateRequestCount()
        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updatePosProductOptionIds(listOf(fixture.posProductOptionId), INVENTORY_PUSHER_TASK)
        }

        assertPushedAsUntracked(fixture.faireOptionToken)
    }

    @Test
    fun `IGNORE untracked option excludes it from push`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619, true)
        val fixture = givenMatchedVariantWithInventory()

        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updateAfterPaginated(after = null, triggeredBy = INVENTORY_PUSHER_TASK)
        }
        assertThat(backendCatalogsInventoryStore.getAvailableQuantity(fixture.faireOptionToken)).isEqualTo(10L)

        setUntrackedInventoryHandling(UntrackedInventoryHandling.IGNORE)
        setTrackInventory(fixture, trackInventory = false)

        backendCatalogsInventoryStore.setAvailableQuantity(fixture.faireOptionToken, 99L)
        backendCatalogsInventoryStore.resetUpdateRequestCount()
        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updateAfterPaginated(after = null, triggeredBy = INVENTORY_PUSHER_TASK)
        }

        assertNothingPushed(fixture.faireOptionToken, expectedQuantity = 99L)
    }

    @Test
    fun `MIRROR_POS untracked option without inventory count is pushed on specific push`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619, true)
        val fixture = givenMatchedVariantWithInventory()

        setUntrackedInventoryHandling(UntrackedInventoryHandling.MIRROR_POS)
        setTrackInventory(fixture, trackInventory = false)
        deleteInventoryCounts(fixture)
        clock.advance(1, TimeUnit.SECONDS)

        backendCatalogsInventoryStore.resetUpdateRequestCount()
        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updatePosProductOptionIds(listOf(fixture.posProductOptionId), INVENTORY_PUSHER_TASK)
        }

        assertPushedAsUntracked(fixture.faireOptionToken)
    }

    @Test
    fun `MIRROR_POS untracked option without inventory count is pushed on incremental paginated run via track_inventory_updated_at`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_INVENTORY_PUSH_MARKER_261030, false)
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619, true)
        val fixture = givenMatchedVariantWithInventory()
        val afterInstant = allRecordTimestamps().max().plusSeconds(1).toJavaInstant()

        // The tracked and untracked branches now share a single `after` checkpoint (see
        // InventoryPusherPage.sq), so track_inventory_updated_at must land strictly after
        // afterInstant for the union's untracked branch to pick this option up.
        clock.advance(2, TimeUnit.SECONDS)

        setUntrackedInventoryHandling(UntrackedInventoryHandling.MIRROR_POS)
        setTrackInventory(fixture, trackInventory = false)
        deleteInventoryCounts(fixture)

        backendCatalogsInventoryStore.resetUpdateRequestCount()
        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updateAfterPaginated(after = afterInstant, triggeredBy = INVENTORY_PUSHER_TASK)
        }

        assertPushedAsUntracked(fixture.faireOptionToken)
    }

    @Test
    fun `MIRROR_POS untracked option with only deleted inventory counts is pushed on incremental paginated run`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_INVENTORY_PUSH_MARKER_261030, false)
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619, true)
        val fixture = givenMatchedVariantWithInventory()
        val afterInstant = allRecordTimestamps().max().plusSeconds(1).toJavaInstant()

        setUntrackedInventoryHandling(UntrackedInventoryHandling.MIRROR_POS)
        setTrackInventory(fixture, trackInventory = false)
        clock.advance(1, TimeUnit.SECONDS)
        softDeleteInventoryCounts(fixture)

        backendCatalogsInventoryStore.resetUpdateRequestCount()
        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updateAfterPaginated(after = afterInstant, triggeredBy = INVENTORY_PUSHER_TASK)
        }

        assertPushedAsUntracked(fixture.faireOptionToken)
    }

    @Test
    fun `MIRROR_POS untracked option with only deleted inventory counts is pushed on full sync`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619, true)
        val fixture = givenMatchedVariantWithInventory()

        setUntrackedInventoryHandling(UntrackedInventoryHandling.MIRROR_POS)
        setTrackInventory(fixture, trackInventory = false)
        softDeleteInventoryCounts(fixture)

        backendCatalogsInventoryStore.resetUpdateRequestCount()
        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updateAfterPaginated(after = null, triggeredBy = INVENTORY_PUSHER_TASK)
        }

        assertPushedAsUntracked(fixture.faireOptionToken)
    }

    @Test
    fun `MIRROR_POS untracked option with no inventory count row at all is pushed on full sync`() {
        // Regression test: before the pusher pagination query was unified into a single UNION,
        // full syncs (after = null) never queried pos_product_options at all, so an option that
        // had never had an inventory_counts row (e.g. always untracked) was silently skipped by a
        // full resync — it was only ever caught by the event-driven per-option push path.
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619, true)
        val fixture = givenMatchedVariantWithInventory()

        setUntrackedInventoryHandling(UntrackedInventoryHandling.MIRROR_POS)
        setTrackInventory(fixture, trackInventory = false)
        deleteInventoryCounts(fixture)

        backendCatalogsInventoryStore.resetUpdateRequestCount()
        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updateAfterPaginated(after = null, triggeredBy = INVENTORY_PUSHER_TASK)
        }

        assertPushedAsUntracked(fixture.faireOptionToken)
    }

    @Test
    fun `pushes once as untracked when a MIRROR_POS option still has a stale active inventory count`() {
        // The union query (see InventoryPusherPage.sq) legitimately returns this external id twice in
        // the same page — once via inventory_counts, once via pos_product_options — since the stale
        // count row is only an eventual-consistency artifact of asynchronous cleanup. Deduping across
        // both occurrences, and resolving the correct (untracked) value, is FaireInventoryUpdater's job.
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619, true)
        val fixture = givenMatchedVariantWithInventory()

        setUntrackedInventoryHandling(UntrackedInventoryHandling.MIRROR_POS)
        setTrackInventory(fixture, trackInventory = false)
        // Deliberately do not delete the inventory count row.

        backendCatalogsInventoryStore.resetUpdateRequestCount()
        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updateAfterPaginated(after = null, triggeredBy = INVENTORY_PUSHER_TASK)
        }

        assertPushedAsUntracked(fixture.faireOptionToken)
    }

    @Test
    fun `mid-run flag disable stops later pages of the same run from covering untracked-only options`() {
        // Regression guard for the union design: includeUntrackedMirrorPos is re-evaluated on every
        // page (not once for the whole run), so a settings change mid-run can switch later pages from
        // the union query to the tracked-only query. This pins the resulting behavior: earlier pages
        // already pushed are unaffected, but untracked-only options reachable only via a later page are
        // silently skipped for the rest of this run (they are picked up again on the next full sync,
        // which the settings change itself triggers).
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619, true)
        setUntrackedInventoryHandling(UntrackedInventoryHandling.MIRROR_POS)

        // Phase 1: create and settle all 3 fixtures (mirrors givenMatchedVariantWithInventory's proven
        // creation → inventory pull → lookup sequence, but with a distinct location per fixture)
        // before mutating any of them.
        val fixtures = (1..3).map { i ->
            val location = shopifyClient.addLocation("mid-run-$i")
            val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
                brandsPosTester = brandsPosTester,
                numberOfProductPairs = 1,
                numberOfOptionPairsPerProduct = 1,
            )
            val faireOptionToken = testProducts.faireProducts.single().options.single().token!!
            val shopifyVariant = testProducts.shopifyProducts.single().variants.single()
            val shopifyVariantExternalId = shopifyVariant.id!!.toString()

            clock.advance(1, TimeUnit.SECONDS)
            shopifyClient.setInventoryLevel(
                inventoryItemId = shopifyVariant.inventoryItemId!!,
                available = 10,
                locationId = location.id!!,
            )
            jobPublisher.publish(ShopifyInventoryLevelPullerJob(identifierToken = brandsPosTester.posLinkToken!!, syncAll = false))

            // posProductOptionId is unused by this test (setTrackInventory/deleteInventoryCounts key
            // off inventoryItemId/shopifyVariantExternalId instead), so it's left as a placeholder here
            // rather than looked up: calling findPosProductOptionId repeatedly within one test to
            // resolve it was unreliable (the pulled option is not always immediately visible to a
            // subsequent read the 2nd/3rd time it's called in a row).
            MatchedVariantInventoryFixture(
                faireOptionToken = faireOptionToken,
                shopifyVariantExternalId = shopifyVariantExternalId,
                posProductOptionId = Id.of(0),
                inventoryItemId = shopifyVariant.inventoryItemId!!,
                locationId = location.id!!,
            )
        }

        // Phase 2: flip each fixture untracked with a strictly increasing track_inventory_updated_at,
        // and drop the (now irrelevant) inventory count rows so each is only reachable via the
        // untracked branch of the union query.
        for (fixture in fixtures) {
            clock.advance(1, TimeUnit.SECONDS)
            setTrackInventory(fixture, trackInventory = false)
            deleteInventoryCounts(fixture)
            backendCatalogsInventoryStore.setAvailableQuantity(fixture.faireOptionToken, 99L)
        }

        backendCatalogsInventoryStore.resetUpdateRequestCount()
        var pageCount = 0
        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updateAfterPaginated(
                after = null,
                triggeredBy = INVENTORY_PUSHER_TASK,
                onPagePushed = {
                    pageCount++
                    if (pageCount == 1) {
                        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619, false)
                    }
                },
            )
        }

        // brandInventoryPusherPageSize = 2 (see module override): the two earliest fixtures land on
        // page 1 and are pushed as untracked before the flag flips; the 3rd is only reachable via the
        // untracked branch, but by the time page 2 runs the query has already fallen back to tracked-only.
        assertThat(backendCatalogsInventoryStore.getUpdateRequestCount()).isEqualTo(2)
        assertThat(backendCatalogsInventoryStore.getAvailableQuantity(fixtures[0].faireOptionToken)).isNull()
        assertThat(backendCatalogsInventoryStore.getAvailableQuantity(fixtures[1].faireOptionToken)).isNull()
        assertThat(backendCatalogsInventoryStore.getAvailableQuantity(fixtures[2].faireOptionToken)).isEqualTo(99L)
    }

    @Test
    fun `deleting a MIRROR_POS option entirely stops it from being pushed without failing the run`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619, true)
        val fixture = givenMatchedVariantWithInventory()

        setUntrackedInventoryHandling(UntrackedInventoryHandling.MIRROR_POS)
        setTrackInventory(fixture, trackInventory = false)
        deleteInventoryCounts(fixture)

        backendCatalogsInventoryStore.resetUpdateRequestCount()
        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updateAfterPaginated(after = null, triggeredBy = INVENTORY_PUSHER_TASK)
        }
        assertPushedAsUntracked(fixture.faireOptionToken)

        clock.advance(1, TimeUnit.SECONDS)
        transactor.callPrimary { session ->
            val dbPosProductOption = session.load(fixture.posProductOptionId)
            dbPosProductOption.delete()
            session.update(dbPosProductOption)
        }

        backendCatalogsInventoryStore.setAvailableQuantity(fixture.faireOptionToken, 99L)
        backendCatalogsInventoryStore.resetUpdateRequestCount()
        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updateAfterPaginated(after = null, triggeredBy = INVENTORY_PUSHER_TASK)
        }

        assertNothingPushed(fixture.faireOptionToken, expectedQuantity = 99L)
    }

    @Test
    fun `an untracked MIRROR_POS option updated after a drained cursor is picked up on the next run`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_INVENTORY_PUSH_MARKER_261030, false)
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619, true)
        setUntrackedInventoryHandling(UntrackedInventoryHandling.MIRROR_POS)
        val fixture = givenMatchedVariantWithInventory()

        var drainedAt: DateTime? = null
        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updateAfterPaginated(
                after = null,
                triggeredBy = INVENTORY_PUSHER_TASK,
                onTimestampDrained = { maxUpdatedAt -> drainedAt = maxUpdatedAt },
            )
        }
        // The option is still tracked here, so this first run only pushes it via the tracked branch —
        // it is not yet reachable via the untracked branch of the union query.
        assertThat(backendCatalogsInventoryStore.getAvailableQuantity(fixture.faireOptionToken)).isEqualTo(10L)
        assertThat(drainedAt).isNotNull()

        clock.advance(1, TimeUnit.SECONDS)
        setTrackInventory(fixture, trackInventory = false)
        deleteInventoryCounts(fixture)

        backendCatalogsInventoryStore.resetUpdateRequestCount()
        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updateAfterPaginated(after = drainedAt!!.toJavaInstant(), triggeredBy = INVENTORY_PUSHER_TASK)
        }

        assertPushedAsUntracked(fixture.faireOptionToken)
    }

    @Test
    fun `an untracked MIRROR_POS option already covered by a drained cursor is not pushed again on the next run`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619, true)
        setUntrackedInventoryHandling(UntrackedInventoryHandling.MIRROR_POS)
        val fixture = givenMatchedVariantWithInventory()
        setTrackInventory(fixture, trackInventory = false)
        deleteInventoryCounts(fixture)

        var drainedAt: DateTime? = null
        backendCatalogsInventoryStore.resetUpdateRequestCount()
        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updateAfterPaginated(
                after = null,
                triggeredBy = INVENTORY_PUSHER_TASK,
                onTimestampDrained = { maxUpdatedAt -> drainedAt = maxUpdatedAt },
            )
        }
        assertPushedAsUntracked(fixture.faireOptionToken)
        assertThat(drainedAt).isNotNull()

        backendCatalogsInventoryStore.setAvailableQuantity(fixture.faireOptionToken, 99L)
        backendCatalogsInventoryStore.resetUpdateRequestCount()
        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            // A real job resumes with a checkpoint strictly past drainedAt: the query treats a
            // Start-cursor `after` equal to a row's own updatedAt as inclusive (a tie could hide an
            // unprocessed sibling), so passing drainedAt back unmodified would re-include this row.
            faireInventoryUpdater.updateAfterPaginated(
                after = drainedAt!!.plusMillis(1).toJavaInstant(),
                triggeredBy = INVENTORY_PUSHER_TASK,
            )
        }

        assertNothingPushed(fixture.faireOptionToken, expectedQuantity = 99L)
    }

    @Test
    fun `tracked option pushes normal quantity regardless of untracked handling preference`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619, true)

        setUntrackedInventoryHandling(UntrackedInventoryHandling.MIRROR_POS)
        val fixture = givenMatchedVariantWithInventory(available = 25)

        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updateAfterPaginated(after = null, triggeredBy = INVENTORY_PUSHER_TASK)
        }

        assertThat(backendCatalogsInventoryStore.getAvailableQuantity(fixture.faireOptionToken)).isEqualTo(25L)
    }

    @Test
    fun `when the untracked inventory handling flag is off untracked options are skipped`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619, false)
        val fixture = givenMatchedVariantWithInventory()

        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updateAfterPaginated(after = null, triggeredBy = INVENTORY_PUSHER_TASK)
        }
        assertThat(backendCatalogsInventoryStore.getAvailableQuantity(fixture.faireOptionToken)).isEqualTo(10L)

        setUntrackedInventoryHandling(UntrackedInventoryHandling.MIRROR_POS)
        setTrackInventory(fixture, trackInventory = false)

        backendCatalogsInventoryStore.setAvailableQuantity(fixture.faireOptionToken, 99L)
        backendCatalogsInventoryStore.resetUpdateRequestCount()
        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireInventoryUpdater.updateAfterPaginated(after = null, triggeredBy = INVENTORY_PUSHER_TASK)
        }

        assertNothingPushed(fixture.faireOptionToken, expectedQuantity = 99L)
    }

    private fun allRecordTimestamps(updatedAfter: Instant? = null): List<DateTime> {
        return transactor.callReplicaReadOnly {
            InventoryCountQueries.getInventoryPusherPage(
                queries = shopIntegrationDatabaseProvider.get().inventoryPusherPageQueries,
                posLinkId = brandsPosTester.posLinkId!!,
                cursor = PusherPaginationCursor.Start,
                updatedAfter = updatedAfter,
                includeUntrackedMirrorPos = false,
                batchSize = 100,
            ).records.map { it.updatedAt }
        }
    }

    private fun givenMatchedVariantWithInventory(available: Long = 10): MatchedVariantInventoryFixture {
        val location = shopifyClient.addLocation("1")
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val faireOptionToken = testProducts.faireProducts.single().options.single().token!!
        val shopifyVariant = testProducts.shopifyProducts.single().variants.single()
        val shopifyVariantExternalId = shopifyVariant.id!!.toString()

        clock.advance(1, TimeUnit.SECONDS)
        shopifyClient.setInventoryLevel(
            inventoryItemId = shopifyVariant.inventoryItemId!!,
            available = available,
            locationId = location.id!!,
        )
        jobPublisher.publish(
            ShopifyInventoryLevelPullerJob(identifierToken = brandsPosTester.posLinkToken!!, syncAll = false),
        )

        return MatchedVariantInventoryFixture(
            faireOptionToken = faireOptionToken,
            shopifyVariantExternalId = shopifyVariantExternalId,
            posProductOptionId = findPosProductOptionId(shopifyVariantExternalId),
            inventoryItemId = shopifyVariant.inventoryItemId!!,
            locationId = location.id!!,
        )
    }

    private fun setUntrackedInventoryHandling(untrackedInventoryHandling: UntrackedInventoryHandling?) {
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    untrackedInventoryHandling = untrackedInventoryHandling?.let {
                        RetailerPosBrandLinkSettings.UntrackedInventoryHandling.valueOf(it.name)
                    },
                ),
            ),
        )
        jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()
    }

    private fun setTrackInventory(
        fixture: MatchedVariantInventoryFixture,
        trackInventory: Boolean,
    ): Id<DbPosProductOption> {
        shopifyClient.setVariantInventoryTracking(fixture.inventoryItemId, tracked = trackInventory)
        jobPublisher.publish(
            ShopifyProductPullerJob(identifierToken = brandsPosTester.posLinkToken!!, syncAll = false),
        )
        return fixture.posProductOptionId
    }

    private fun deleteInventoryCounts(fixture: MatchedVariantInventoryFixture) {
        transactor.callPrimary { session ->
            val inventoryCounts = InventoryCountQueries.findByPosProductOptionExternalIds(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                posProductOptionExternalIds = listOf(fixture.shopifyVariantExternalId),
            )
            for (inventoryCount in inventoryCounts) {
                session.delete(inventoryCount)
            }
        }
    }

    private fun softDeleteInventoryCounts(fixture: MatchedVariantInventoryFixture) {
        shopifyClient.deleteInventoryItemAtLocation(fixture.inventoryItemId, fixture.locationId)
        shopifyWebhookService.flushWebhookQueue(true)
    }

    private fun findPosProductOptionId(shopifyVariantExternalId: String): Id<DbPosProductOption> {
        return transactor.callPrimaryReadOnly { session ->
            PosProductOptionQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = shopifyVariantExternalId,
            ).id
        }
    }

    private fun assertPushedAsUntracked(faireOptionToken: String) {
        assertThat(backendCatalogsInventoryStore.getUpdateRequestCount()).isEqualTo(1)
        assertThat(backendCatalogsInventoryStore.getAvailableQuantity(faireOptionToken)).isNull()
    }

    private fun assertNothingPushed(faireOptionToken: String, expectedQuantity: Long) {
        assertThat(backendCatalogsInventoryStore.getUpdateRequestCount()).isEqualTo(0)
        assertThat(backendCatalogsInventoryStore.getAvailableQuantity(faireOptionToken)).isEqualTo(expectedQuantity)
    }

    private data class MatchedVariantInventoryFixture(
        val faireOptionToken: String,
        val shopifyVariantExternalId: String,
        val posProductOptionId: Id<DbPosProductOption>,
        val inventoryItemId: Long,
        val locationId: Long,
    )
}
