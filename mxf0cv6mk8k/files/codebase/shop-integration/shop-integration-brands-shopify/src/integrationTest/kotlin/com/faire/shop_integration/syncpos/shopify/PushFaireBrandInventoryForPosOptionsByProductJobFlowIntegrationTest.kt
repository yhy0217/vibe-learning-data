package com.faire.shop_integration.syncpos.shopify

import com.faire.catalogs.products.inventory.FakeBackendCatalogsInventoryStore
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.product_match.PushFaireBrandInventoryForPosOptionsByProductJob
import com.faire.shop_integration.faire.brand.product_match.PushFaireBrandInventoryForPosOptionsByProductJobHandler
import com.faire.shop_integration.faire.brand.product_match.PushFaireBrandInventoryForPosOptionsJob
import com.faire.shop_integration.faire.brand.product_match.PushFaireBrandInventoryForPosOptionsJobHandler
import com.faire.shop_integration.faire.brand.sync.inventory.FaireInventoryUpdater
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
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
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class PushFaireBrandInventoryForPosOptionsByProductJobFlowIntegrationTest {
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
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var backendCatalogsInventoryStore: FakeBackendCatalogsInventoryStore

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var pushInventoryForPosOptionsJobHandler: PushFaireBrandInventoryForPosOptionsJobHandler

    @Inject
    private lateinit var pushInventoryForPosOptionsByProductJobHandler: PushFaireBrandInventoryForPosOptionsByProductJobHandler

    private lateinit var brandsPosTester: BrandsPosTester
    private var locationId: Long = 0L

    @BeforeEach
    fun setup() {
        shopifyMerchantDataStores.createDefaultLocationOnInit = false

        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandsPosTester.toggleInventorySyncSetting(syncInventory = true)
        shopifyWebhookService.toggleWebhooks(enable = true)
        locationId = shopifyClient.addLocation("1").id!!

        clock.advance(1, TimeUnit.HOURS)
    }

    @Test
    fun `published by-product inventory push job runs end to end against real db state`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val shopifyProduct = testProducts.shopifyProducts.single()
        val shopifyVariant = shopifyProduct.variants.single()
        val faireOptionToken = testProducts.faireProducts.single().options.single().token

        clock.advance(1, TimeUnit.DAYS)
        shopifyClient.setInventoryCountForAllVariantsAtLocation(
            shopifyProducts = listOf(shopifyProduct),
            locationId = locationId,
            amount = 17,
        )
        shopifyWebhookService.flushWebhookQueue()

        backendCatalogsInventoryStore.resetUpdateRequestCount()
        jobPublisher.clearJobs<PushFaireBrandInventoryForPosOptionsByProductJob>()

        val (posProductOptionId, parentJob) = transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbPosProductOption = PosProductOptionQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = shopifyVariant.id!!.toString(),
            )
            Pair(
                dbPosProductOption.id,
                PushFaireBrandInventoryForPosOptionsJob(
                    identifierToken = brandsPosTester.brandLinkToken!!,
                    posProductOptionIds = listOf(dbPosProductOption.id),
                    triggeredBy = FaireInventoryUpdater.InventoryPushType.PRODUCT_MATCH,
                ),
            )
        }

        val dispatchRun = pushInventoryForPosOptionsJobHandler.handle(parentJob)
        assertThat(dispatchRun.state).isEqualTo(RunState.DONE)

        val byProductJob = jobPublisher.takePublishedJobs<PushFaireBrandInventoryForPosOptionsByProductJob>().single()
        assertThat(byProductJob.posProductOptionIds).containsExactly(posProductOptionId)
        assertThat(byProductJob.triggeredBy).isEqualTo(FaireInventoryUpdater.InventoryPushType.PRODUCT_MATCH)

        val byProductRun = pushInventoryForPosOptionsByProductJobHandler.handle(byProductJob)
        assertThat(byProductRun.state).isEqualTo(RunState.DONE)

        assertThat(backendCatalogsInventoryStore.getUpdateRequestCount()).isGreaterThan(0)
        assertThat(
            brandFaireInternalClient.getAllAvailableInventoryCounts(brandsPosTester.brandToken),
        ).containsEntry(faireOptionToken, 17L)
    }

    @Test
    fun `dispatcher handles more than one chunk of pos option ids`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val shopifyVariant = testProducts.shopifyProducts.single().variants.single()

        val validPosProductOptionId = transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            PosProductOptionQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = shopifyVariant.id!!.toString(),
            ).id
        }
        val fakePosOptionIds = (1L..1000L).map { offset ->
            Id.of<DbPosProductOption>(9_000_000_000L + offset)
        }
        val oversizedPosOptionIds = fakePosOptionIds + validPosProductOptionId

        jobPublisher.clearJobs<PushFaireBrandInventoryForPosOptionsByProductJob>()
        val parentJob = PushFaireBrandInventoryForPosOptionsJob(
            identifierToken = brandsPosTester.brandLinkToken!!,
            posProductOptionIds = oversizedPosOptionIds,
            triggeredBy = FaireInventoryUpdater.InventoryPushType.PRODUCT_MATCH,
        )

        val dispatchRun = pushInventoryForPosOptionsJobHandler.handle(parentJob)
        assertThat(dispatchRun.state).isEqualTo(RunState.DONE)

        val byProductJob = jobPublisher.takePublishedJobs<PushFaireBrandInventoryForPosOptionsByProductJob>().single()
        assertThat(byProductJob.posProductOptionIds).containsExactly(validPosProductOptionId)
        assertThat(byProductJob.triggeredBy).isEqualTo(FaireInventoryUpdater.InventoryPushType.PRODUCT_MATCH)
    }
}
