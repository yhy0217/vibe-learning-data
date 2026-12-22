package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.data.BrandOrder
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalShipment
import com.faire.retailers.internal_service.InternalUpdateShipmentsFromShopifyFulfillmentsResponse
import com.faire.retailers.internal_service.ShopifyFulfillmentSyncSkipReason
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.PosOrderFulfillmentStatus
import com.faire.shop_integration.PosOrderFulfillmentSyncStatus
import com.faire.shop_integration.faire.brand.FaireBrandOrderExternalState
import com.faire.shop_integration.faire.brand.order_match.BrandOrderFulfillmentSyncStatusQueries
import com.faire.shop_integration.faire.brand.order_match.BrandShopifyOrderMatchTestHelper
import com.faire.shop_integration.faire.brand.order_match.DbBrandOrderFulfillmentSyncStatus.FulfillmentSyncStatus
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import com.faire.shop_integration.faire.brand.sync.brandorder.metrics.ShippingCostNeededLeftMetric
import com.faire.shop_integration.faire.brand.sync.brandorder.metrics.ShippingCostNeededLeftMetric.How
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.DbPosOrder
import com.faire.shop_integration.syncpos.common.persistence.DbPosOrderFulfillment
import com.faire.shop_integration.syncpos.common.persistence.PosOrderFulfillmentQueries
import com.faire.test.Requirement
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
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
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.util.concurrent.TimeUnit

private const val SHIPPING_COST_TRACKING_CODE = "SHIPPING_COST_TRACK"

@MiskTest(startService = true)
@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)
internal class BrandOrderShippingCostLifecycleTest {
    @MiskTestModule
    val module: Module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var orderMatchHelper: BrandShopifyOrderMatchTestHelper

    @Inject
    private lateinit var clock: TestClock
    @Inject
    private lateinit var settingsMutator: SettingsMutator
    @Inject
    private lateinit var orderUpdateListener: FaireBrandOrderUpdateListener
    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var fulfillmentUpdateService: FaireBrandOrderFulfillmentPushService
    @Inject
    private lateinit var statusService: BrandOrderFulfillmentSyncStatusService
    @Inject
    private lateinit var shopifyOrderTagsGraphQLClient: FakeShopifyOrderTagsGraphQLClient

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var posOrderId: Id<DbPosOrder>
    private var shopifyOrderId = 0L

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandFaireInternalClient.clearUpdateShipmentsFromShopifyFulfillmentsCalls()
        brandFaireInternalClient.updateShipmentsFromShopifyFulfillmentsResponse =
            InternalUpdateShipmentsFromShopifyFulfillmentsResponse()

        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(
                session = session,
                posLinkToken = brandsPosTester.posLinkToken!!,
            )!!
            dbBrandLink.enableShopifyFulfillmentSync()
            session.update(dbBrandLink)
        }
        val order = orderMatchHelper.setUpOrderMatchData(brandsPosTester)
        posOrderId = transactor.callPrimary { session ->
            val dbMatch = FaireBrandOrderMatchQueries.singleOrNullByBrandOrderToken(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                brandOrderToken = order.token!!.toToken(),
            )!!
            val dbPosOrder = dbMatch.pos_order!!
            shopifyOrderId = dbPosOrder.external_id.toLong()
            DbPosOrderFulfillment.Factory.create(
                session = session,
                posLink = dbMatch.brand_link.pos_link,
                posOrder = dbPosOrder,
                externalId = shopifyOrderId.toString(),
                trackingCompany = "USPS",
                trackingNumber = SHIPPING_COST_TRACKING_CODE,
                trackingNumbers = listOf(SHIPPING_COST_TRACKING_CODE),
                status = PosOrderFulfillmentStatus.SUCCESS,
                externalUpdatedAt = clock.currentInstant(),
            )
            dbPosOrder.id
        }
        jobPublisher.runJobs(shouldRunJobs = false)
    }

    @Test
    @Requirement("SCS-1-2")
    fun `shipping cost updates do not queue an order pull with rollout off`() {
        val id = posOrderId
        val token = getFaireOrder(id).token!!.toToken<BRAND_ORDER>()
        settingsMutator.writeSingleValue(ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014, false)
        jobPublisher.clearJobs<PullSingleFaireBrandOrderJob>()
        jobPublisher.clearDelayedJobQueue()

        transactor.callPrimary { session -> orderUpdateListener.onShippingCostUpdated(session, token) }

        assertThat(jobPublisher.takePublishedJobs<PullSingleFaireBrandOrderJob>()).isEmpty()
        assertThat(jobPublisher.getDelayedJobsByType<PullSingleFaireBrandOrderJob>()).isEmpty()
    }

    @Test
    @Requirement("SCS-1-2")
    fun `a Faire order pull queues no additional tag job with rollout off`() {
        val id = posOrderId
        val token = getFaireOrder(id).token!!.toToken<BRAND_ORDER>()
        jobPublisher.runJobs(shouldRunJobs = false)
        settingsMutator.writeSingleValue(ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014, false)
        jobPublisher.clearJobs<RecalculateBrandFulfillmentSyncTagJob>()
        jobPublisher.clearJobs<ReconcileBrandOrderShippingCostJob>()
        jobPublisher.clearJobs<FaireBrandOrderMatchChangedEventJob>()
        jobPublisher.clearJobs<PullSingleFaireBrandOrderJob>()

        jobPublisher.publish(PullSingleFaireBrandOrderJob(brandsPosTester.brandToken, token, splitBrandOrderToken = null))
        assertThat(jobPublisher.processJobsOfType<PullSingleFaireBrandOrderJob>()).isEqualTo(1)
        assertThat(jobPublisher.processJobsOfType<FaireBrandOrderMatchChangedEventJob>()).isEqualTo(1)

        assertThat(jobPublisher.takePublishedJobs<RecalculateBrandFulfillmentSyncTagJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<ReconcileBrandOrderShippingCostJob>()).isEmpty()
    }

    @ParameterizedTest
    @EnumSource(BrandOrder.State::class, names = ["CANCELED", "DELIVERED"])
    @Requirement("SCS-16-4", "SCS-26-2", "SCS-26-2-S1")
    fun `terminal Faire order leaves the hold without a failure tag after a pull`(state: BrandOrder.State) {
        val id = setupShippingCostHold()
        val order = getFaireOrder(id)
        brandFaireInternalClient.updateOrder(order.copy(state = state))

        refreshOrder(id)

        assertStatus(id, FulfillmentSyncStatus.SKIPPED, ShopifyFulfillmentSyncSkipReason.valueOf(state.name))
        assertShippingCostNeededTagAbsent()
        assertFailureTagAbsent()
    }

    @Test
    @Requirement("SCS-16-4", "SCS-26-2", "SCS-26-2-S2")
    fun `payment initiated clears the hold only at the next sync`() {
        val id = setupShippingCostHold()
        refreshOrder(id)
        assertShippingCostNeededTagPresent()
        brandFaireInternalClient.updateShipmentsFromShopifyFulfillmentsResponse =
            InternalUpdateShipmentsFromShopifyFulfillmentsResponse(
                skipped = true,
                skipReason = ShopifyFulfillmentSyncSkipReason.PAYMENT_INITIATED,
            )

        fulfillmentUpdateService.updateFulfillments(id)
        processFulfillmentSyncTagJobs()

        assertStatus(id, FulfillmentSyncStatus.SKIPPED, ShopifyFulfillmentSyncSkipReason.PAYMENT_INITIATED)
        assertShippingCostNeededTagAbsent()
        assertFailureTagAbsent()
    }

    @Test
    @Requirement("SCS-17-2", "SCS-24-1")
    fun `shipping cost event refreshes a shipped portal order without pushing fulfillments`() {
        val id = setupShippingCostHold()
        val order = getFaireOrder(id)
        brandFaireInternalClient.updateOrder(
            order.copy(
                state = BrandOrder.State.SHIPPED,
                shipments = listOf(InternalShipment(token = Token.generate<SHIPMENT>().id, trackingCode = SHIPPING_COST_TRACKING_CODE)),
            ),
        )

        refreshOrder(id)

        assertStatus(id, FulfillmentSyncStatus.MANUAL_RESOLVED, null)
        assertShippingCostNeededTagAbsent()
        assertFailureTagAbsent()
    }

    @ParameterizedTest
    @EnumSource(BrandOrder.State::class, names = ["CANCELED", "DELIVERED"])
    @Requirement("SCS-16-4", "SCS-16-4-S7")
    fun `terminal Faire order clears an error tag with no shipments and no sync`(state: BrandOrder.State) {
        val id = setupShippingCostHold()
        setErrorStatus(id)
        brandFaireInternalClient.updateOrder(getFaireOrder(id).copy(state = state))

        refreshOrder(id)

        assertStatus(id, FulfillmentSyncStatus.ERRORED, null)
        assertFailureTagAbsent()
    }

    @Test
    @Requirement("SCS-16-4", "SCS-16-4-S6")
    fun `portal shipment clears an error tag through the pull`() {
        val id = setupShippingCostHold()
        setErrorStatus(id)
        brandFaireInternalClient.updateOrder(
            getFaireOrder(id).copy(shipments = listOf(InternalShipment(token = Token.generate<SHIPMENT>().id, trackingCode = SHIPPING_COST_TRACKING_CODE))),
        )

        refreshOrder(id)

        assertFailureTagAbsent()
    }

    @Test
    @Requirement("SCS-24-1", "SCS-17-2", "SCS-16-4")
    fun `canceled Shopify fulfillment clears shipping cost hold and tag after a pull`() {
        val id = setupShippingCostHold()
        transactor.callPrimary { session ->
            val dbPosOrder = session.load<DbPosOrder>(id)
            val dbFulfillment = PosOrderFulfillmentQueries.findByPosOrderId(session, dbPosOrder.pos_link_id, id).single()
            DbPosOrderFulfillment.Factory.update(
                dbFulfillment = dbFulfillment,
                trackingCompany = dbFulfillment.trackingCompany,
                trackingNumber = dbFulfillment.trackingNumber,
                trackingNumbers = dbFulfillment.trackingNumbers,
                status = PosOrderFulfillmentStatus.CANCELLED,
                externalUpdatedAt = clock.currentInstant(),
            )
            session.update(dbFulfillment)
        }

        refreshOrder(id)

        assertStatus(id, FulfillmentSyncStatus.SKIPPED, ShopifyFulfillmentSyncSkipReason.SHOPIFY_FULFILLMENT_SYNC_SKIP_REASON_UNKNOWN)
        assertShippingCostNeededTagAbsent()
        assertFailureTagAbsent()
        val blockStatus = brandsPosTester.inBrandLinkScope { statusService.getStatus(shopifyOrderId.toString()) }
        with(blockStatus) {
            assertThat(status).isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_INFO_ONLY)
            assertThat(skipReason).isNull()
            assertThat(shippingCostNeededShipments).isEmpty()
        }
    }

    @Test
    fun `match changes reconcile the hold in a separate job before recalculating tags`() {
        val id = setupShippingCostHold()
        jobPublisher.clearJobs<FaireBrandOrderMatchChangedEventJob>()
        jobPublisher.clearJobs<ReconcileBrandOrderShippingCostJob>()
        transactor.callPrimary { session ->
            val dbMatch = FaireBrandOrderMatchQueries.singleOrNullByPosOrder(session, session.load(id))!!
            dbMatch.brand_order.state = FaireBrandOrderExternalState.CANCELED
            session.update(dbMatch.brand_order)
            jobPublisher.publish(FaireBrandOrderMatchChangedEventJob(brandsPosTester.brandLinkToken!!, dbMatch.id))
        }
        jobPublisher.clearJobs<RecalculateBrandFulfillmentSyncTagJob>()

        assertThat(jobPublisher.processJobsOfType<FaireBrandOrderMatchChangedEventJob>()).isEqualTo(1)

        assertStatus(id, FulfillmentSyncStatus.SKIPPED, ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED)
        assertThat(jobPublisher.takePublishedJobs<RecalculateBrandFulfillmentSyncTagJob>()).isEmpty()
        assertThat(jobPublisher.processJobsOfType<ReconcileBrandOrderShippingCostJob>()).isEqualTo(1)
        assertStatus(id, FulfillmentSyncStatus.SKIPPED, ShopifyFulfillmentSyncSkipReason.CANCELED)
        assertThat(jobPublisher.processJobsOfType<RecalculateBrandFulfillmentSyncTagJob>()).isPositive()
        assertShippingCostNeededTagAbsent()
    }

    @ParameterizedTest
    @EnumSource(How::class, names = ["CANCELED", "DELIVERED", "RESOLVED_ON_FAIRE", "OTHER"])
    @Requirement("SCS-35-2", "SCS-35-2-S2")
    fun `lifecycle records how a cost hold ends`(expectedHow: How) {
        val id = setupShippingCostHold()
        val order = getFaireOrder(id)
        when (expectedHow) {
            How.CANCELED -> brandFaireInternalClient.updateOrder(order.copy(state = BrandOrder.State.CANCELED))
            How.DELIVERED -> brandFaireInternalClient.updateOrder(order.copy(state = BrandOrder.State.DELIVERED))
            How.RESOLVED_ON_FAIRE -> brandFaireInternalClient.updateOrder(
                order.copy(
                    shipments = listOf(
                        InternalShipment(token = Token.generate<SHIPMENT>().id, trackingCode = SHIPPING_COST_TRACKING_CODE),
                    ),
                ),
            )
            How.OTHER -> transactor.callPrimary { session ->
                val dbFulfillment = PosOrderFulfillmentQueries.findByPosOrderId(session, brandsPosTester.posLinkId!!, id).single()
                DbPosOrderFulfillment.Factory.update(
                    dbFulfillment = dbFulfillment,
                    trackingCompany = dbFulfillment.trackingCompany,
                    trackingNumber = dbFulfillment.trackingNumber,
                    trackingNumbers = dbFulfillment.trackingNumbers,
                    status = PosOrderFulfillmentStatus.CANCELLED,
                    externalUpdatedAt = clock.currentInstant(),
                )
                session.update(dbFulfillment)
            }
            How.FORM, How.PAYMENT_INITIATED -> error("Not a lifecycle exit")
        }

        refreshOrder(id)

        assertThatMetric(ShippingCostNeededLeftMetric)
            .withLabels(ShippingCostNeededLeftMetric.Labels.HOW withValue expectedHow)
            .hasCountOf(1)
    }

    private fun getFaireOrder(id: Id<DbPosOrder>): InternalBrandOrder {
        val token = transactor.callPrimaryReadOnly { session ->
            FaireBrandOrderMatchQueries.singleOrNullByPosOrder(session, session.load(id))!!.brand_order.token
        }
        return brandFaireInternalClient.getBrandOrder(token).brandOrder!!
    }

    private fun refreshOrder(id: Id<DbPosOrder>) {
        jobPublisher.clearDelayedJobQueue()
        jobPublisher.clearJobs<PullSingleFaireBrandOrderJob>()
        jobPublisher.clearJobs<FaireBrandOrderMatchChangedEventJob>()
        jobPublisher.clearJobs<PushSingleFaireBrandOrderFulfillmentJob>()
        brandFaireInternalClient.clearUpdateShipmentsFromShopifyFulfillmentsCalls()
        val orderToken = getFaireOrder(id).token!!.toToken<BRAND_ORDER>()
        transactor.callPrimary { session -> orderUpdateListener.onShippingCostUpdated(session, orderToken) }
        val delayedPulls = jobPublisher.getDelayedJobsByType<PullSingleFaireBrandOrderJob>()
        assertThat(delayedPulls).allSatisfy { delayed ->
            assertThat(delayed.publishAt).isBetween(clock.currentDateTime(), clock.currentDateTime().plusSeconds(1))
        }
        clock.advance(1, TimeUnit.SECONDS)
        jobPublisher.processDelayedJobs()
        val pulls = jobPublisher.takePublishedJobs<PullSingleFaireBrandOrderJob>()
        assertThat(pulls).hasSize(1)
        with(pulls.single()) {
            assertThat(identifierToken).isEqualTo(brandsPosTester.brandToken)
            assertThat(splitBrandOrderToken).isNull()
        }
        jobPublisher.publish(pulls.single())
        assertThat(jobPublisher.processJobsOfType<PullSingleFaireBrandOrderJob>()).isEqualTo(1)
        assertThat(jobPublisher.processJobsOfType<FaireBrandOrderMatchChangedEventJob>()).isEqualTo(1)
        assertThat(jobPublisher.processJobsOfType<ReconcileBrandOrderShippingCostJob>()).isEqualTo(1)
        processFulfillmentSyncTagJobs()
        assertThat(jobPublisher.takePublishedJobs<PushSingleFaireBrandOrderFulfillmentJob>()).isEmpty()
        assertThat(brandFaireInternalClient.getUpdateShipmentsFromShopifyFulfillmentsCalls()).isEmpty()
    }

    private fun assertStatus(
        id: Id<DbPosOrder>,
        expectedStatus: FulfillmentSyncStatus,
        expectedReason: ShopifyFulfillmentSyncSkipReason?,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbMatch = FaireBrandOrderMatchQueries.singleOrNullByPosOrder(session, session.load(id))!!
            val dbStatus = BrandOrderFulfillmentSyncStatusQueries.singleOrNullByBrandOrderMatchId(session, dbMatch.id)!!
            with(dbStatus) {
                assertThat(fulfillmentSyncStatus).isEqualTo(expectedStatus)
                assertThat(fulfillmentSyncSkipReason).isEqualTo(expectedReason)
            }
        }
    }

    private fun assertShippingCostNeededTagPresent() {
        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(brandsPosTester.posMerchantId, shopifyOrderId))
            .contains(BrandOrderFulfillmentSyncTagService.SHIPPING_COST_NEEDED_TAG)
    }

    private fun assertShippingCostNeededTagAbsent() {
        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(brandsPosTester.posMerchantId, shopifyOrderId))
            .doesNotContain(BrandOrderFulfillmentSyncTagService.SHIPPING_COST_NEEDED_TAG)
    }

    private fun assertFailureTagAbsent() {
        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(brandsPosTester.posMerchantId, shopifyOrderId))
            .doesNotContain(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)
    }

    private fun holdForShippingCost() {
        brandFaireInternalClient.updateShipmentsFromShopifyFulfillmentsResponse =
            InternalUpdateShipmentsFromShopifyFulfillmentsResponse(
                skipped = true,
                skipReason = ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED,
            )
    }

    private fun setupShippingCostHold(): Id<DbPosOrder> {
        val id = posOrderId
        jobPublisher.runJobs(shouldRunJobs = false)
        holdForShippingCost()
        fulfillmentUpdateService.updateFulfillments(id)
        processFulfillmentSyncTagJobs()
        assertShippingCostNeededTagPresent()
        return id
    }

    private fun processFulfillmentSyncTagJobs() {
        jobPublisher.processJobsOfType<RecalculateBrandFulfillmentSyncTagJob>()
    }

    private fun setErrorStatus(id: Id<DbPosOrder>) {
        transactor.callPrimary { session ->
            val dbMatch = FaireBrandOrderMatchQueries.singleOrNullByPosOrder(session, session.load(id))!!
            val dbStatus = BrandOrderFulfillmentSyncStatusQueries.singleOrNullByBrandOrderMatchId(session, dbMatch.id)!!
            dbStatus.fulfillmentSyncStatus = FulfillmentSyncStatus.ERRORED
            dbStatus.fulfillmentSyncSkipReason = null
            session.update(dbStatus)
        }
        processFulfillmentSyncTagJobs()
        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(brandsPosTester.posMerchantId, shopifyOrderId))
            .contains(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)
    }
}
