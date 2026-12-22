package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.brands.BrandEvent
import com.faire.cluster.lock.RefreshableGlobalLock
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobRunResultsTracker
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_BRAND_ORDER_FULFILLMENT_TAG_RESYNC_261130
import com.faire.shop_integration.converters.ConversionConstants.FULFILLMENT_TAGS
import com.faire.shop_integration.converters.ConversionConstants.FULFILLMENT_TAG_FULFILLED_BY_FAIRE
import com.faire.shop_integration.converters.ConversionConstants.FULFILLMENT_TAG_SELF_FULFILLED
import com.faire.shop_integration.faire.brand.FaireBrandOrderExternalState
import com.faire.shop_integration.faire.brand.order_match.BrandShopifyOrderMatchTestHelper
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.PosTestDefaults
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyOrderTagsGraphQLClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Module
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class BrandOrderFulfillmentTagResyncerTest {
    @MiskTestModule
    val module: Module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandShopifyOrderMatchTestHelper: BrandShopifyOrderMatchTestHelper

    @Inject
    private lateinit var shopifyOrderTagsGraphQLClient: FakeShopifyOrderTagsGraphQLClient

    @Inject
    private lateinit var resyncer: BrandOrderFulfillmentTagResyncer

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var refreshableGlobalLock: RefreshableGlobalLock

    @Inject
    private lateinit var jobResultsTracker: JobRunResultsTracker

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .completeIntegrationOnboarding()
            .buildBrandTester()
        brandsPosTester.togglePushOrderSetting(true)
        clock.advance(1, TimeUnit.MINUTES)
    }

    @Test
    fun `flip to FAIRE swaps self-fulfilled tag for fulfilled-by-faire tag`() {
        val (brandOrderMatchId, orderId) = setupOrderMatchAtCreatePersisted(fbfEnrolled = true)
        resyncTo(brandOrderMatchId, BrandOrder.FulfilledBy.BRAND)
        assertOnlyFulfillmentTag(orderId, FULFILLMENT_TAG_SELF_FULFILLED)

        resyncTo(brandOrderMatchId, BrandOrder.FulfilledBy.FAIRE)

        assertOnlyFulfillmentTag(orderId, FULFILLMENT_TAG_FULFILLED_BY_FAIRE)
    }

    @Test
    fun `flip to BRAND swaps fulfilled-by-faire tag for self-fulfilled tag`() {
        val (brandOrderMatchId, orderId) = setupOrderMatchAtCreatePersisted(fbfEnrolled = true)
        resyncTo(brandOrderMatchId, BrandOrder.FulfilledBy.FAIRE)
        assertOnlyFulfillmentTag(orderId, FULFILLMENT_TAG_FULFILLED_BY_FAIRE)

        resyncTo(brandOrderMatchId, BrandOrder.FulfilledBy.BRAND)

        assertOnlyFulfillmentTag(orderId, FULFILLMENT_TAG_SELF_FULFILLED)
    }

    @Test
    fun `does not change tags when rollout setting is disabled`() {
        val (brandOrderMatchId, orderId) = setupOrderMatchAtCreatePersisted(fbfEnrolled = true)
        resyncTo(brandOrderMatchId, BrandOrder.FulfilledBy.BRAND)
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_BRAND_ORDER_FULFILLMENT_TAG_RESYNC_261130, false)

        assertTagsUnchangedAfterFlipToFaire(brandOrderMatchId, orderId)
    }

    @Test
    fun `flip to BRAND swaps the tag after the brand leaves FBF`() {
        val (brandOrderMatchId, orderId) = setupOrderMatchAtCreatePersisted(fbfEnrolled = true)
        resyncTo(brandOrderMatchId, BrandOrder.FulfilledBy.FAIRE)
        assertOnlyFulfillmentTag(orderId, FULFILLMENT_TAG_FULFILLED_BY_FAIRE)
        setFulfilledByFaireStatus(FulfilledByFaireStatusType.NOT_ENROLLED)

        resyncTo(brandOrderMatchId, BrandOrder.FulfilledBy.BRAND)

        assertOnlyFulfillmentTag(orderId, FULFILLMENT_TAG_SELF_FULFILLED)
    }

    @Test
    fun `does not change tags on delivered orders`() {
        val (brandOrderMatchId, orderId) = setupOrderMatchAtCreatePersisted(fbfEnrolled = true)
        resyncTo(brandOrderMatchId, BrandOrder.FulfilledBy.BRAND)
        setState(brandOrderMatchId, FaireBrandOrderExternalState.DELIVERED)

        assertTagsUnchangedAfterFlipToFaire(brandOrderMatchId, orderId)
    }

    @Test
    fun `does not change tags on canceled orders`() {
        val (brandOrderMatchId, orderId) = setupOrderMatchAtCreatePersisted(fbfEnrolled = true)
        resyncTo(brandOrderMatchId, BrandOrder.FulfilledBy.BRAND)
        setState(brandOrderMatchId, FaireBrandOrderExternalState.CANCELED)

        assertTagsUnchangedAfterFlipToFaire(brandOrderMatchId, orderId)
    }

    @Test
    fun `fulfilledBy change publishes resync job for the synced match`() {
        val (brandOrderMatchId, _) = setupOrderMatchAtCreatePersisted(fbfEnrolled = true)
        jobPublisher.clearJobs(ResyncBrandOrderFulfillmentTagJob::class.java)

        setFulfilledBy(brandOrderMatchId, BrandOrder.FulfilledBy.FAIRE)

        assertThat(jobPublisher.publishedJobs<ResyncBrandOrderFulfillmentTagJob>())
            .extracting<Id<DbFaireBrandOrderMatch>> { it.brandOrderMatchId }
            .containsExactly(brandOrderMatchId)
    }

    @Test
    fun `fulfilledBy change publishes resync job when brand is not enrolled in FBF`() {
        val (brandOrderMatchId, _) = setupOrderMatchAtCreatePersisted(fbfEnrolled = false)
        jobPublisher.clearJobs(ResyncBrandOrderFulfillmentTagJob::class.java)

        setFulfilledBy(brandOrderMatchId, BrandOrder.FulfilledBy.FAIRE)

        assertThat(jobPublisher.publishedJobs<ResyncBrandOrderFulfillmentTagJob>())
            .extracting<Id<DbFaireBrandOrderMatch>> { it.brandOrderMatchId }
            .containsExactly(brandOrderMatchId)
    }

    @Test
    fun `fulfilledBy change that keeps the same tag does not publish resync job`() {
        val (brandOrderMatchId, _) = setupOrderMatchAtCreatePersisted(fbfEnrolled = true)
        setFulfilledBy(brandOrderMatchId, null)
        jobPublisher.clearJobs(ResyncBrandOrderFulfillmentTagJob::class.java)

        setFulfilledBy(brandOrderMatchId, BrandOrder.FulfilledBy.BRAND)

        assertThat(jobPublisher.publishedJobs<ResyncBrandOrderFulfillmentTagJob>()).isEmpty()
    }

    @Test
    fun `unrelated brand order update does not publish resync job`() {
        val (brandOrderMatchId, _) = setupOrderMatchAtCreatePersisted(fbfEnrolled = true)
        jobPublisher.clearJobs(ResyncBrandOrderFulfillmentTagJob::class.java)

        setState(brandOrderMatchId, FaireBrandOrderExternalState.IN_TRANSIT)

        assertThat(jobPublisher.publishedJobs<ResyncBrandOrderFulfillmentTagJob>()).isEmpty()
    }

    @Test
    fun `resync job retries later without touching tags while another job holds the match lock`() {
        val (brandOrderMatchId, orderId) = setupOrderMatchAtCreatePersisted(fbfEnrolled = true)
        resyncTo(brandOrderMatchId, BrandOrder.FulfilledBy.BRAND)
        val lockName = ResyncBrandOrderFulfillmentTagJob(
            identifierToken = brandsPosTester.brandLinkToken!!,
            brandOrderMatchId = brandOrderMatchId,
            brandToken = brandsPosTester.brandToken,
        ).lockName
        jobResultsTracker.trackResultsFor<ResyncBrandOrderFulfillmentTagJob>()

        refreshableGlobalLock.tryAcquire(lockName = lockName, lockDuration = JobLocker.DEFAULT_LOCK_DURATION) {
            setFulfilledBy(brandOrderMatchId, BrandOrder.FulfilledBy.FAIRE)
        }

        assertThat(jobResultsTracker.getJobRunResults<ResyncBrandOrderFulfillmentTagJob>().map { it.state })
            .containsExactly(RunState.NOT_READY)
        assertOnlyFulfillmentTag(orderId, FULFILLMENT_TAG_SELF_FULFILLED)
    }

    private fun assertOnlyFulfillmentTag(orderId: Long, expectedTag: String) {
        assertThat(tagsFor(orderId).filter { it in FULFILLMENT_TAGS })
            .containsExactly(expectedTag)
    }

    private fun tagsFor(orderId: Long): Set<String> =
        shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, orderId)

    private fun resyncTo(brandOrderMatchId: Id<DbFaireBrandOrderMatch>, fulfilledBy: BrandOrder.FulfilledBy) {
        setFulfilledBy(brandOrderMatchId, fulfilledBy)
        resyncer.resyncTag(brandOrderMatchId, brandsPosTester.brandToken)
    }

    private fun assertTagsUnchangedAfterFlipToFaire(brandOrderMatchId: Id<DbFaireBrandOrderMatch>, orderId: Long) {
        val tagsBefore = tagsFor(orderId)
        shopifyOrderTagsGraphQLClient.removedTags.clear()

        resyncTo(brandOrderMatchId, BrandOrder.FulfilledBy.FAIRE)

        assertThat(tagsFor(orderId)).isEqualTo(tagsBefore)
        assertThat(shopifyOrderTagsGraphQLClient.removedTags).isEmpty()
    }

    private fun setupOrderMatchAtCreatePersisted(fbfEnrolled: Boolean): Pair<Id<DbFaireBrandOrderMatch>, Long> {
        if (fbfEnrolled) {
            setFulfilledByFaireStatus(FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
        }
        val order = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)
        return transactor.callPrimaryReadOnly { session ->
            val dbOrderMatch = FaireBrandOrderMatchQueries.singleOrNullByBrandOrderToken(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                brandOrderToken = order.token!!.toToken<BRAND_ORDER>(),
            )!!
            Pair(dbOrderMatch.id, dbOrderMatch.pos_order!!.external_id.toLong())
        }
    }

    private fun setFulfilledByFaireStatus(status: FulfilledByFaireStatusType) {
        val brandEvent = eventBus.listPublishedEvents<BrandEvent>().last { it.token == brandsPosTester.brandToken }
        eventBus.simulatePublish(brandEvent.copy(version = brandEvent.version + 1, fulfilledByFaireStatus = status))
    }

    private fun setState(brandOrderMatchId: Id<DbFaireBrandOrderMatch>, state: FaireBrandOrderExternalState) {
        transactor.callPrimary<Unit> { session ->
            val dbOrderMatch = session.load<DbFaireBrandOrderMatch>(brandOrderMatchId)
            dbOrderMatch.brand_order.state = state
            session.update(dbOrderMatch.brand_order)
        }
    }

    private fun setFulfilledBy(brandOrderMatchId: Id<DbFaireBrandOrderMatch>, fulfilledBy: BrandOrder.FulfilledBy?) {
        transactor.callPrimary<Unit> { session ->
            val dbOrderMatch = session.load<DbFaireBrandOrderMatch>(brandOrderMatchId)
            dbOrderMatch.brand_order.fulfilledBy = fulfilledBy
            session.update(dbOrderMatch.brand_order)
        }
    }
}
