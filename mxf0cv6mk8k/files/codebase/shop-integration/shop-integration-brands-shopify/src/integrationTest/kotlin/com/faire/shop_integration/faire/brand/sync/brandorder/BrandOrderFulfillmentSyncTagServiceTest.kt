package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.toToken
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobRunResultsTracker
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.retailers.internal_service.ShopifyFulfillmentSyncSkipReason
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.PosOrderFulfillmentStatus
import com.faire.shop_integration.faire.brand.DbFaireBrandShipment
import com.faire.shop_integration.faire.brand.FaireBrandOrderExternalState
import com.faire.shop_integration.faire.brand.order_match.BrandOrderFulfillmentSyncStatusQueries
import com.faire.shop_integration.faire.brand.order_match.BrandShopifyOrderMatchTestHelper
import com.faire.shop_integration.faire.brand.order_match.DbBrandOrderFulfillmentSyncStatus
import com.faire.shop_integration.faire.brand.order_match.DbBrandOrderFulfillmentSyncStatus.FulfillmentSyncStatus
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import com.faire.shop_integration.syncpos.common.persistence.DbPosOrderFulfillment
import com.faire.test.Requirement
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.PosTestDefaults
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyOrderTagsGraphQLClient
import com.faire.test.shop_integration.jobs.FakeLosingJobLocker
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Module
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import java.util.concurrent.TimeUnit

private const val COST_NEEDED_FULFILLMENT_EXTERNAL_ID = "cost-needed-fulfillment"
private const val COST_NEEDED_TRACKING_COMPANY = "UPS"
private const val COST_NEEDED_TRACKING_CODE = "TRACK123"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)
internal class BrandOrderFulfillmentSyncTagServiceTest {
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
    private lateinit var tagService: BrandOrderFulfillmentSyncTagService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var jobResultsTracker: JobRunResultsTracker

    @Inject
    private lateinit var jobLocker: JobLocker

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        jobPublisher.runJobs(shouldRunJobs = false)
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .completeIntegrationOnboarding()
            .buildBrandTester()
        brandsPosTester.togglePushOrderSetting(true)
        clock.advance(1, TimeUnit.MINUTES)
    }

    @Test
    @Requirement("SCS-16-4", "SCS-16-4-S3")
    fun `an error with a Faire shipment removes the failure tag`() {
        settingsMutator.writeSingleValue(ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014, true)
        val (brandOrderMatchId, orderId) = setupOrderMatchAtCreatePersisted()
        persistSyncStatus(brandOrderMatchId, FulfillmentSyncStatus.ERRORED)
        tagService.recalculateTag(brandOrderMatchId)
        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, orderId))
            .contains(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)

        persistShipmentForMatch(brandOrderMatchId)
        tagService.recalculateTag(brandOrderMatchId)

        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, orderId))
            .doesNotContain(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)
    }

    @Test
    @Requirement("SCS-16-4", "SCS-16-4-S4")
    fun `Shopify cancellation publishes a tag job and removes the failure tag`() {
        settingsMutator.writeSingleValue(ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014, true)
        val (brandOrderMatchId, orderId) = setupOrderMatchAtCreatePersisted()
        persistSyncStatus(brandOrderMatchId, FulfillmentSyncStatus.ERRORED)
        tagService.recalculateTag(brandOrderMatchId)
        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, orderId))
            .contains(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)
        jobPublisher.clearJobs<RecalculateBrandFulfillmentSyncTagJob>()

        setPosOrderCancelledAt(brandOrderMatchId)

        val jobs = jobPublisher.takePublishedJobs<RecalculateBrandFulfillmentSyncTagJob>()
        assertThat(jobs).hasSize(1)
        assertThat(jobs.single().brandOrderMatchId).isEqualTo(brandOrderMatchId)
        jobPublisher.publish(jobs.single())
        jobPublisher.processJobsOfType<RecalculateBrandFulfillmentSyncTagJob>()
        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, orderId))
            .doesNotContain(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)
    }

    @Test
    @Requirement("SCS-16-4", "SCS-16-4-S4")
    fun `Shopify cancellation removes the cost tag without changing the hold`() {
        val (matchId, orderId) = setupOrderMatchAtCreatePersisted()
        persistSyncStatus(matchId, FulfillmentSyncStatus.SKIPPED, ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED)
        processCostTagJobs()
        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, orderId))
            .contains(BrandOrderFulfillmentSyncTagService.SHIPPING_COST_NEEDED_TAG)
        jobPublisher.clearJobs<RecalculateBrandFulfillmentSyncTagJob>()

        setPosOrderCancelledAt(matchId)
        processCostTagJobs()

        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, orderId))
            .doesNotContain(BrandOrderFulfillmentSyncTagService.SHIPPING_COST_NEEDED_TAG)
        transactor.callPrimaryReadOnly { session ->
            assertThat(BrandOrderFulfillmentSyncStatusQueries.singleOrNullByBrandOrderMatchId(session, matchId)!!.fulfillmentSyncSkipReason)
                .isEqualTo(ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED)
        }
    }

    @Test
    @Requirement("SCS-16-4", "SCS-33-1", "SCS-16-4-S5")
    fun `an already shipped skip gets neither sync tag`() {
        val (matchId, orderId) = setupOrderMatchAtCreatePersisted()
        persistSyncStatus(matchId, FulfillmentSyncStatus.SKIPPED, ShopifyFulfillmentSyncSkipReason.ORDER_ALREADY_SHIPPED)

        tagService.recalculateTag(matchId)

        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, orderId))
            .doesNotContain(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG, BrandOrderFulfillmentSyncTagService.SHIPPING_COST_NEEDED_TAG)
    }

    private fun processCostTagJobs() {
        jobPublisher.processJobsOfType<RecalculateBrandFulfillmentSyncTagJob>()
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    @Requirement("SCS-1-2", "SCS-16-4")
    fun `match refresh queues tag recalculation only with rollout enabled`(enabled: Boolean) {
        val (matchId, _) = setupOrderMatchAtCreatePersisted()
        settingsMutator.writeSingleValue(ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014, enabled)
        jobPublisher.runJobs(shouldRunJobs = false)
        jobPublisher.clearJobs<RecalculateBrandFulfillmentSyncTagJob>()
        jobPublisher.clearJobs<FaireBrandOrderMatchChangedEventJob>()
        jobPublisher.clearJobs<ReconcileBrandOrderShippingCostJob>()

        jobPublisher.publish(FaireBrandOrderMatchChangedEventJob(brandsPosTester.brandLinkToken!!, matchId))
        assertThat(jobPublisher.processJobsOfType<FaireBrandOrderMatchChangedEventJob>()).isEqualTo(1)
        assertThat(jobPublisher.takePublishedJobs<RecalculateBrandFulfillmentSyncTagJob>()).isEmpty()
        if (enabled) {
            assertThat(jobPublisher.processJobsOfType<ReconcileBrandOrderShippingCostJob>()).isEqualTo(1)
        } else {
            assertThat(jobPublisher.takePublishedJobs<ReconcileBrandOrderShippingCostJob>()).isEmpty()
        }

        val jobs = jobPublisher.takePublishedJobs<RecalculateBrandFulfillmentSyncTagJob>()
        if (enabled) {
            assertThat(jobs).isNotEmpty().allSatisfy { job ->
                assertThat(job.brandOrderMatchId).isEqualTo(matchId)
            }
        } else {
            assertThat(jobs).isEmpty()
        }
    }

    @ParameterizedTest
    @EnumSource(FaireBrandOrderExternalState::class, names = ["CANCELED", "DELIVERED"])
    @Requirement("SCS-16-4", "SCS-16-4-S7")
    fun `terminal Faire state removes a failure tag without shipments`(state: FaireBrandOrderExternalState) {
        val (matchId, orderId) = setupOrderMatchAtCreatePersisted()
        persistSyncStatus(matchId, FulfillmentSyncStatus.ERRORED)
        tagService.recalculateTag(matchId)
        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, orderId))
            .contains(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)

        setOrderState(matchId, state)
        tagService.recalculateTag(matchId)

        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, orderId))
            .doesNotContain(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)
    }

    @Test
    @Requirement("SCS-1-2")
    fun `disabled rollout only mutates the legacy failure tag`() {
        settingsMutator.writeSingleValue(ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014, false)
        val (brandOrderMatchId, orderId) = setupOrderMatchAtCreatePersisted()
        persistSyncStatus(
            brandOrderMatchId,
            FulfillmentSyncStatus.SKIPPED,
            ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED,
        )
        shopifyOrderTagsGraphQLClient.removedTags.clear()

        tagService.recalculateTag(brandOrderMatchId)

        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, orderId))
            .contains(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)
            .doesNotContain(BrandOrderFulfillmentSyncTagService.SHIPPING_COST_NEEDED_TAG)
        assertThat(shopifyOrderTagsGraphQLClient.removedTags)
            .doesNotContain(BrandOrderFulfillmentSyncTagService.SHIPPING_COST_NEEDED_TAG)
    }

    @ParameterizedTest
    @EnumSource(ShopifyFulfillmentSyncSkipReason::class, names = ["PAYMENT_INITIATED", "CANCELED", "DELIVERED", "MIXED_FULFILLMENT_METHODS"])
    @Requirement("SCS-16-4", "SCS-16-4-S1")
    fun `skips remove the failure tag without adding a cost tag`(reason: ShopifyFulfillmentSyncSkipReason) {
        settingsMutator.writeSingleValue(ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014, true)
        val (brandOrderMatchId, orderId) = setupOrderMatchAtCreatePersisted()
        persistSyncStatus(brandOrderMatchId, FulfillmentSyncStatus.ERRORED)
        tagService.recalculateTag(brandOrderMatchId)
        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, orderId))
            .contains(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)

        updateSyncStatus(brandOrderMatchId, FulfillmentSyncStatus.SKIPPED)
        updateSyncSkipReasonOnly(brandOrderMatchId, reason)

        tagService.recalculateTag(brandOrderMatchId)

        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, orderId))
            .doesNotContain(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG, BrandOrderFulfillmentSyncTagService.SHIPPING_COST_NEEDED_TAG)
    }

    @Test
    @Requirement("SCS-16-4", "SCS-16-4-S2")
    fun `recalculateTag adds failure tag when sync status is ERRORED and there are no shipments`() {
        val (brandOrderMatchId, orderId) = setupOrderMatchAtCreatePersisted()
        persistSyncStatus(brandOrderMatchId, FulfillmentSyncStatus.ERRORED)

        tagService.recalculateTag(brandOrderMatchId)

        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, orderId))
            .contains(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)
    }

    @Test
    fun `recalculateTag removes failure tag when sync status is SUCCEEDED`() {
        val (brandOrderMatchId, orderId) = setupOrderMatchAtCreatePersisted()

        persistSyncStatus(brandOrderMatchId, FulfillmentSyncStatus.ERRORED)
        tagService.recalculateTag(brandOrderMatchId)
        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, orderId))
            .contains(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)

        updateSyncStatus(brandOrderMatchId, FulfillmentSyncStatus.SUCCEEDED)
        tagService.recalculateTag(brandOrderMatchId)

        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, orderId))
            .doesNotContain(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)
    }

    @Test
    @Requirement("SCS-1-2")
    fun `recalculateTag removes failure tag when sync status is SKIPPED but order has shipments`() {
        settingsMutator.writeSingleValue(ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014, false)
        val (brandOrderMatchId, orderId) = setupOrderMatchAtCreatePersisted()

        persistSyncStatus(brandOrderMatchId, FulfillmentSyncStatus.SKIPPED)
        tagService.recalculateTag(brandOrderMatchId)
        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, orderId))
            .contains(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)

        persistShipmentForMatch(brandOrderMatchId)
        tagService.recalculateTag(brandOrderMatchId)

        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, orderId))
            .doesNotContain(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)
    }

    @Test
    @Requirement("SCS-1-2")
    fun `disabled rollout leaves delivered lifecycle skips untagged`() {
        settingsMutator.writeSingleValue(ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014, false)
        val (brandOrderMatchId, orderId) = setupOrderMatchAtCreatePersisted()
        setOrderState(brandOrderMatchId, FaireBrandOrderExternalState.DELIVERED)
        persistSyncStatus(
            brandOrderMatchId,
            FulfillmentSyncStatus.SKIPPED,
            ShopifyFulfillmentSyncSkipReason.DELIVERED,
        )

        tagService.recalculateTag(brandOrderMatchId)

        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, orderId))
            .doesNotContain(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)
    }

    @Test
    @Requirement("SCS-16-4")
    fun `delivered skip with Faire shipments does not add a failure tag`() {
        val (brandOrderMatchId, orderId) = setupOrderMatchAtCreatePersisted()
        persistShipmentForMatch(brandOrderMatchId)
        setOrderState(brandOrderMatchId, FaireBrandOrderExternalState.DELIVERED)
        persistSyncStatus(
            brandOrderMatchId,
            FulfillmentSyncStatus.SKIPPED,
            ShopifyFulfillmentSyncSkipReason.DELIVERED,
        )

        tagService.recalculateTag(brandOrderMatchId)

        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, orderId))
            .doesNotContain(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)
    }

    @Test
    @Requirement("SCS-16-4")
    fun `payment initiated skip with Faire shipments does not add a failure tag`() {
        val (brandOrderMatchId, orderId) = setupOrderMatchAtCreatePersisted()
        persistShipmentForMatch(brandOrderMatchId)
        persistSyncStatus(
            brandOrderMatchId,
            FulfillmentSyncStatus.SKIPPED,
            ShopifyFulfillmentSyncSkipReason.PAYMENT_INITIATED,
        )

        tagService.recalculateTag(brandOrderMatchId)

        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, orderId))
            .doesNotContain(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)
    }

    @Test
    fun `recalculateTag removes failure tag when no sync status row exists`() {
        val (brandOrderMatchId, orderId) = setupOrderMatchAtCreatePersisted()

        tagService.recalculateTag(brandOrderMatchId)

        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, orderId))
            .doesNotContain(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)
    }

    @Test
    @Requirement("SCS-1-2")
    fun `recalculateTag returns without calling Shopify when Shopify order is cancelled`() {
        settingsMutator.writeSingleValue(ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014, false)
        val (brandOrderMatchId, orderId) = setupOrderMatchAtCreatePersisted()
        setPosOrderCancelledAt(brandOrderMatchId)
        persistSyncStatus(brandOrderMatchId, FulfillmentSyncStatus.SKIPPED)
        jobPublisher.clearJobs<RecalculateBrandFulfillmentSyncTagJob>()

        tagService.recalculateTag(brandOrderMatchId)

        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, orderId))
            .doesNotContain(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)
    }

    @Test
    @Requirement("SCS-1-2")
    fun `recalculateTag returns without calling Shopify when Shopify order is cancelled but Faire order is not`() {
        settingsMutator.writeSingleValue(ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014, false)
        val (brandOrderMatchId, orderId) = setupOrderMatchAtCreatePersisted()
        setPosOrderCancelledAt(brandOrderMatchId)
        setOrderState(brandOrderMatchId, FaireBrandOrderExternalState.PROCESSING)
        persistSyncStatus(brandOrderMatchId, FulfillmentSyncStatus.SKIPPED)
        jobPublisher.clearJobs<RecalculateBrandFulfillmentSyncTagJob>()

        tagService.recalculateTag(brandOrderMatchId)

        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, orderId))
            .doesNotContain(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)
    }

    @Test
    @Requirement("SCS-1-2")
    fun `recalculateTag returns without calling Shopify when order is DELIVERED`() {
        settingsMutator.writeSingleValue(ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014, false)
        val (brandOrderMatchId, orderId) = setupOrderMatchAtCreatePersisted()
        setOrderState(brandOrderMatchId, FaireBrandOrderExternalState.DELIVERED)
        persistSyncStatus(brandOrderMatchId, FulfillmentSyncStatus.SKIPPED)
        jobPublisher.clearJobs<RecalculateBrandFulfillmentSyncTagJob>()

        tagService.recalculateTag(brandOrderMatchId)

        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, orderId))
            .doesNotContain(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)
    }

    @Test
    fun `RecalculateBrandFulfillmentSyncTagJob completes for cancelled Shopify order`() {
        val (brandOrderMatchId, _) = setupOrderMatchAtCreatePersisted()
        setPosOrderCancelledAt(brandOrderMatchId)
        jobPublisher.clearJobs<RecalculateBrandFulfillmentSyncTagJob>()

        publishRecalculateBrandFulfillmentSyncTagJob(brandOrderMatchId)

        assertThatCode {
            jobPublisher.processJobsOfType<RecalculateBrandFulfillmentSyncTagJob>()
        }.doesNotThrowAnyException()
    }

    @Test
    fun `RecalculateBrandFulfillmentSyncTagJob retries when Shopify API throws`() {
        val (brandOrderMatchId, _) = setupOrderMatchAtCreatePersisted()
        persistSyncStatus(brandOrderMatchId, FulfillmentSyncStatus.SKIPPED)
        jobPublisher.clearJobs<RecalculateBrandFulfillmentSyncTagJob>()

        shopifyOrderTagsGraphQLClient.throwOnOrderTagRequest = RuntimeException("Shopify unavailable")
        jobResultsTracker.trackResultsFor<RecalculateBrandFulfillmentSyncTagJob>()
        publishRecalculateBrandFulfillmentSyncTagJob(brandOrderMatchId)

        assertThat(jobPublisher.processJobsOfType<RecalculateBrandFulfillmentSyncTagJob>()).isEqualTo(1)

        val results = jobResultsTracker.getJobRunResults<RecalculateBrandFulfillmentSyncTagJob>()
        assertThat(results.isNotEmpty()).isTrue()
        assertThat(results).allMatch { it.state == RunState.RETRY }

        assertThat(
            TestErrorAppender.takeEntries().map { it.message },
        ).anyMatch { it.startsWith("job finished job.name=RecalculateBrandFulfillmentSyncTagJobHandler job.state=RETRY") }
    }

    @Test
    fun `losing a recalculation lock after work republishes the job instead of aborting`() {
        val (matchId, _) = setupOrderMatchAtCreatePersisted()
        jobPublisher.runJobs(shouldRunJobs = false)
        jobPublisher.clearJobs<RecalculateBrandFulfillmentSyncTagJob>()
        val job = RecalculateBrandFulfillmentSyncTagJob(brandsPosTester.brandLinkToken!!, matchId)
        val handler = RecalculateBrandFulfillmentSyncTagJobHandler(
            brandOrderFulfillmentSyncTagService = tagService,
            jobLocker = FakeLosingJobLocker(jobLocker),
            jobPublisher = jobPublisher,
        )

        val result = brandsPosTester.inBrandLinkScope { handler.handleInTokenScope(job) }

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(jobPublisher.delayedJobs<RecalculateBrandFulfillmentSyncTagJob>()).containsExactly(job)
        clock.advance(5, TimeUnit.SECONDS)
        jobPublisher.processDelayedJobs()
        assertThat(jobPublisher.processJobsOfType<RecalculateBrandFulfillmentSyncTagJob>()).isEqualTo(1)
    }

    @Test
    fun `BrandOrderFulfillmentSyncStatusEntityListener publishes job on insert and update`() {
        val brandOrderMatchId = setupOrderMatchAtCreatePersisted().first
        jobPublisher.clearJobs<RecalculateBrandFulfillmentSyncTagJob>()

        persistSyncStatus(brandOrderMatchId, FulfillmentSyncStatus.SKIPPED)
        val insertJobs = jobPublisher.takePublishedJobs<RecalculateBrandFulfillmentSyncTagJob>()
        assertThat(insertJobs).hasSize(1)
        assertThat(insertJobs.single().brandOrderMatchId).isEqualTo(brandOrderMatchId)

        jobPublisher.clearJobs<RecalculateBrandFulfillmentSyncTagJob>()
        updateSyncStatus(brandOrderMatchId, FulfillmentSyncStatus.SUCCEEDED)
        val updateJobs = jobPublisher.takePublishedJobs<RecalculateBrandFulfillmentSyncTagJob>()
        assertThat(updateJobs).hasSize(1)
        assertThat(updateJobs.single().brandOrderMatchId).isEqualTo(brandOrderMatchId)
    }

    @Test
    fun `BrandOrderFulfillmentSyncStatusEntityListener publishes job when only skip reason changes`() {
        val brandOrderMatchId = setupOrderMatchAtCreatePersisted().first
        persistSyncStatus(
            brandOrderMatchId = brandOrderMatchId,
            status = FulfillmentSyncStatus.SKIPPED,
            skipReason = ShopifyFulfillmentSyncSkipReason.PAYMENT_INITIATED,
        )
        jobPublisher.clearJobs<RecalculateBrandFulfillmentSyncTagJob>()

        updateSyncSkipReasonOnly(brandOrderMatchId, ShopifyFulfillmentSyncSkipReason.DELIVERED)

        assertThat(jobPublisher.takePublishedJobs<RecalculateBrandFulfillmentSyncTagJob>()).hasSize(1)
    }

    @Test
    @Requirement("SCS-15-1", "SCS-16-4")
    fun `reason only transitions into and out of cost needed recalculate the Shopify tags`() {
        val (brandOrderMatchId, orderId) = setupOrderMatchAtCreatePersisted()
        transactor.callPrimary { session ->
            val dbMatch = session.load(brandOrderMatchId)
            DbPosOrderFulfillment.Factory.create(
                session = session,
                posLink = dbMatch.brand_link.pos_link,
                posOrder = dbMatch.pos_order!!,
                externalId = COST_NEEDED_FULFILLMENT_EXTERNAL_ID,
                trackingCompany = COST_NEEDED_TRACKING_COMPANY,
                trackingNumber = COST_NEEDED_TRACKING_CODE,
                trackingNumbers = listOf(COST_NEEDED_TRACKING_CODE),
                status = PosOrderFulfillmentStatus.SUCCESS,
                externalUpdatedAt = clock.currentInstant(),
            )
        }
        persistSyncStatus(
            brandOrderMatchId,
            FulfillmentSyncStatus.SKIPPED,
            ShopifyFulfillmentSyncSkipReason.MIXED_FULFILLMENT_METHODS,
        )
        jobPublisher.processJobsOfType<RecalculateBrandFulfillmentSyncTagJob>()
        jobPublisher.clearJobs<RecalculateBrandFulfillmentSyncTagJob>()
        updateSyncSkipReasonOnly(brandOrderMatchId, ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED)
        assertThat(jobPublisher.processJobsOfType<RecalculateBrandFulfillmentSyncTagJob>()).isEqualTo(1)
        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, orderId))
            .contains(BrandOrderFulfillmentSyncTagService.SHIPPING_COST_NEEDED_TAG)
            .doesNotContain(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)
        jobPublisher.clearJobs<RecalculateBrandFulfillmentSyncTagJob>()
        updateSyncSkipReasonOnly(brandOrderMatchId, ShopifyFulfillmentSyncSkipReason.PAYMENT_INITIATED)
        assertThat(jobPublisher.processJobsOfType<RecalculateBrandFulfillmentSyncTagJob>()).isEqualTo(1)
        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, orderId))
            .doesNotContain(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)
            .doesNotContain(BrandOrderFulfillmentSyncTagService.SHIPPING_COST_NEEDED_TAG)
    }

    @Test
    fun `FaireBrandShipmentFulfillmentTagEntityListener publishes job on shipment soft delete`() {
        val brandOrderMatchId = setupOrderMatchAtCreatePersisted().first
        val shipmentId = persistShipmentForMatch(brandOrderMatchId)
        jobPublisher.clearJobs<RecalculateBrandFulfillmentSyncTagJob>()

        softDeleteShipment(shipmentId)

        val publishedJobs = jobPublisher.takePublishedJobs<RecalculateBrandFulfillmentSyncTagJob>()
        assertThat(publishedJobs).hasSize(1)
        assertThat(publishedJobs.single().brandOrderMatchId).isEqualTo(brandOrderMatchId)
    }

    @Test
    fun `FaireBrandShipmentFulfillmentTagEntityListener publishes job on shipment insert`() {
        val brandOrderMatchId = setupOrderMatchAtCreatePersisted().first
        jobPublisher.clearJobs<RecalculateBrandFulfillmentSyncTagJob>()

        persistShipmentForMatch(brandOrderMatchId)

        val publishedJobs = jobPublisher.takePublishedJobs<RecalculateBrandFulfillmentSyncTagJob>()
        assertThat(publishedJobs).hasSize(1)
        assertThat(publishedJobs.single().brandOrderMatchId).isEqualTo(brandOrderMatchId)
    }

    private fun setPosOrderCancelledAt(brandOrderMatchId: Id<DbFaireBrandOrderMatch>) {
        transactor.callPrimary<Unit> { session ->
            val dbOrderMatch = session.load<DbFaireBrandOrderMatch>(brandOrderMatchId)
            dbOrderMatch.pos_order!!.cancelledAt = clock.currentInstant()
            session.update(dbOrderMatch.pos_order!!)
        }
    }

    private fun setOrderState(brandOrderMatchId: Id<DbFaireBrandOrderMatch>, state: FaireBrandOrderExternalState) {
        transactor.callPrimary<Unit> { session ->
            val dbOrderMatch = session.load<DbFaireBrandOrderMatch>(brandOrderMatchId)
            dbOrderMatch.brand_order.state = state
            session.update(dbOrderMatch)
        }
    }

    private fun publishRecalculateBrandFulfillmentSyncTagJob(brandOrderMatchId: Id<DbFaireBrandOrderMatch>) {
        jobPublisher.publish(
            RecalculateBrandFulfillmentSyncTagJob(
                identifierToken = brandsPosTester.brandLinkToken!!,
                brandOrderMatchId = brandOrderMatchId,
            ),
        )
    }

    private fun setupOrderMatchAtCreatePersisted(): Pair<Id<DbFaireBrandOrderMatch>, Long> {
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

    private fun persistSyncStatus(
        brandOrderMatchId: Id<DbFaireBrandOrderMatch>,
        status: FulfillmentSyncStatus,
        skipReason: ShopifyFulfillmentSyncSkipReason? = null,
    ) {
        transactor.callPrimary { session ->
            session.save(
                DbBrandOrderFulfillmentSyncStatus.create(
                    brandOrderMatchId = brandOrderMatchId,
                    fulfillmentSyncStatus = status,
                    fulfillmentSyncSkipReason = skipReason,
                ),
            )
        }
    }

    private fun updateSyncStatus(brandOrderMatchId: Id<DbFaireBrandOrderMatch>, status: FulfillmentSyncStatus) {
        transactor.callPrimary<Unit> { session ->
            val existing = BrandOrderFulfillmentSyncStatusQueries.singleOrNullByBrandOrderMatchId(session, brandOrderMatchId)!!
            existing.fulfillmentSyncStatus = status
            session.update(existing)
        }
    }

    private fun updateSyncSkipReasonOnly(
        brandOrderMatchId: Id<DbFaireBrandOrderMatch>,
        skipReason: ShopifyFulfillmentSyncSkipReason,
    ) {
        transactor.callPrimary<Unit> { session ->
            val existing = BrandOrderFulfillmentSyncStatusQueries.singleOrNullByBrandOrderMatchId(session, brandOrderMatchId)!!
            existing.fulfillmentSyncSkipReason = skipReason
            session.update(existing)
        }
    }

    private fun softDeleteShipment(shipmentId: Id<DbFaireBrandShipment>) {
        transactor.callPrimary<Unit> { session ->
            val dbShipment = session.load<DbFaireBrandShipment>(shipmentId)
            dbShipment.deleted = true
            session.update(dbShipment)
        }
    }

    private fun persistShipmentForMatch(brandOrderMatchId: Id<DbFaireBrandOrderMatch>): Id<DbFaireBrandShipment> {
        return transactor.callPrimary { session ->
            val dbOrderMatch = session.load<DbFaireBrandOrderMatch>(brandOrderMatchId)
            val dbShipment = DbFaireBrandShipment(
                token = Token.generate<SHIPMENT>(),
                dbBrandOrder = dbOrderMatch.brand_order,
                trackingCode = "TRACK123",
                provider = null,
            )
            session.save(dbShipment)
            dbShipment.id
        }
    }
}
