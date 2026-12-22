package com.faire.shop_integration.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.toId
import com.faire.shop_integration.faire.brand.order_match.BrandShopifyOrderMatchTestHelper
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatchTable
import com.faire.shop_integration.faire.brand.product_match.PushFaireBrandInventoryForPosOptionsJob
import com.faire.shop_integration.faire.brand.sync.brandorder.CancelSingleFaireBrandOrderJob
import com.faire.shop_integration.faire.brand.sync.inventory.FaireBrandInventoryPusherJob
import com.faire.shop_integration.faire.brand.sync.inventory.FaireInventoryUpdater.InventoryPushType.INVENTORY_BULK_UPDATE_EVENT
import com.faire.shop_integration.faire.brand.sync.inventory.FaireInventoryUpdater.InventoryPushType.INVENTORY_UPDATE_EVENT_FOR_SINGLE_PRODUCT_OPTION
import com.faire.shop_integration.syncpos.common.persistence.DbPosOrder
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.listener.PosProductOptionData
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.DecoyBrandLinkSeeder
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.callPrimaryReadOnlyWithoutIndexChecking
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val DECOY_TEST_SHOP_ID = "shopify-second-test-store"
private val OPTION_ID = 123.toId<DbPosProductOption>()

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class BrandPosSyncEventListenerBrandLinkBaselineTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var listener: BrandPosSyncEventListener

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var decoyBrandLinkSeeder: DecoyBrandLinkSeeder

    @Inject
    private lateinit var brandShopifyOrderMatchTestHelper: BrandShopifyOrderMatchTestHelper

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var ownPosLinkToken: Token<RETAILER_POS_LINK>
    private lateinit var ownBrandLinkToken: Token<RETAILER_POS_BRAND_LINK>

    @BeforeEach
    fun setUp() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .completeIntegrationOnboarding()
            .buildBrandTester()
        ownPosLinkToken = brandsPosTester.posLinkToken!!
        ownBrandLinkToken = decoyBrandLinkSeeder.brandLinkToken(ownPosLinkToken)
    }

    @Test
    fun `an inventory update publishes a push keyed to the link of the store it came from`() {
        stopRunningJobsAndSeedNewerDecoyLink()

        listener.onInventoryCountUpdated(ownPosLinkToken, setOf(inventoryOption()))

        with(jobPublisher.takePublishedJobs<PushFaireBrandInventoryForPosOptionsJob>().single()) {
            assertThat(identifierToken).isEqualTo(ownBrandLinkToken)
            assertThat(posProductOptionIds).containsExactly(OPTION_ID)
            assertThat(triggeredBy).isEqualTo(INVENTORY_UPDATE_EVENT_FOR_SINGLE_PRODUCT_OPTION)
        }
    }

    @Test
    fun `a bulk inventory update publishes a push keyed by brand, not by link`() {
        stopRunningJobsAndSeedNewerDecoyLink()

        listener.onInventoryCountUpdated(ownPosLinkToken, setOf())

        with(jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>().single()) {
            assertThat(identifierToken).isEqualTo(brandsPosTester.brandToken)
            assertThat(syncAll).isFalse()
            assertThat(triggeredBy).isEqualTo(INVENTORY_BULK_UPDATE_EVENT)
        }
        assertThat(jobPublisher.takePublishedJobs<PushFaireBrandInventoryForPosOptionsJob>()).isEmpty()
    }

    @Test
    fun `an order cancel publishes a cancel keyed to the link of the store it came from when order push is on`() {
        val (expectedMatchId, posOrderId) = setUpOrderMatch(pushOrders = true)
        stopRunningJobsAndSeedNewerDecoyLink()

        listener.onPosOrderCancelled(ownPosLinkToken, posOrderId)

        with(jobPublisher.takePublishedJobs<CancelSingleFaireBrandOrderJob>().single()) {
            assertThat(identifierToken).isEqualTo(ownBrandLinkToken)
            assertThat(matchId).isEqualTo(expectedMatchId)
        }
    }

    @Test
    fun `an order cancel publishes nothing when order push is off on the link of the store it came from`() {
        val (_, posOrderId) = setUpOrderMatch(pushOrders = false)
        stopRunningJobsAndSeedNewerDecoyLink()

        listener.onPosOrderCancelled(ownPosLinkToken, posOrderId)

        assertThat(jobPublisher.takePublishedJobs<CancelSingleFaireBrandOrderJob>()).isEmpty()
    }

    private fun stopRunningJobsAndSeedNewerDecoyLink() {
        jobPublisher.runJobs(shouldRunJobs = false)
        jobPublisher.takePublishedJobs<PushFaireBrandInventoryForPosOptionsJob>()
        jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()
        jobPublisher.takePublishedJobs<CancelSingleFaireBrandOrderJob>()
        decoyBrandLinkSeeder.seedActiveLink(
            brandToken = brandsPosTester.brandToken,
            shopifyStoreId = DECOY_TEST_SHOP_ID,
            updatedAt = clock.currentDateTime().plusHours(1),
        )
    }

    private fun setUpOrderMatch(pushOrders: Boolean): Pair<Id<DbFaireBrandOrderMatch>, Id<DbPosOrder>> {
        brandsPosTester.toggleAutomaticSkuMatching(true)
        brandsPosTester.togglePushOrderSetting(true)
        brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)
        brandsPosTester.togglePushOrderSetting(pushOrders)
        return transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbOrderMatch = session.createYawnCriteria(DbFaireBrandOrderMatchTable).uniqueResult()!!
            dbOrderMatch.id to dbOrderMatch.pos_order!!.id
        }
    }

    private fun inventoryOption(): PosProductOptionData = PosProductOptionData(
        id = OPTION_ID,
        externalId = "external-option-id",
        oldSku = null,
        newSku = null,
    )
}
