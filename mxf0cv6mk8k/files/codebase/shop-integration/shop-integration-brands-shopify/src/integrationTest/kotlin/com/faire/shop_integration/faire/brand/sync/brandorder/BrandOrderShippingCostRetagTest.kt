package com.faire.shop_integration.faire.brand.sync.brandorder

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createDryRun
import app.cash.backfila.embedded.createWetRun
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.toToken
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.BrandOrder
import com.faire.proto.shopify.ShopifyOrder
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.retailers.internal_service.InternalShipment
import com.faire.retailers.internal_service.InternalUpdateShipmentsFromShopifyFulfillmentsResponse
import com.faire.retailers.internal_service.ShopifyFulfillmentSyncSkipReason
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.FulfillmentSyncPreference
import com.faire.shop_integration.GetPosOrderFulfillmentSyncStatusResponse
import com.faire.shop_integration.PosOrderFulfillmentStatus
import com.faire.shop_integration.PosOrderFulfillmentSyncStatus
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.backfill.ShopifyShippingCostEnablementRetagBackfill
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.DbFaireBrandShipment
import com.faire.shop_integration.faire.brand.FaireBrandOrderExternalState
import com.faire.shop_integration.faire.brand.order_match.BrandOrderFulfillmentSyncStatusQueries
import com.faire.shop_integration.faire.brand.order_match.DbBrandOrderFulfillmentSyncStatus
import com.faire.shop_integration.faire.brand.order_match.DbBrandOrderFulfillmentSyncStatus.FulfillmentSyncStatus
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosOrder
import com.faire.shop_integration.syncpos.common.persistence.DbPosOrderFulfillment
import com.faire.shop_integration.syncpos.common.persistence.PosOrderFulfillmentQueries
import com.faire.test.LogLevel
import com.faire.test.Requirement
import com.faire.test.WithLogLevel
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
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.time.Instant
import java.util.concurrent.TimeUnit

private const val TRACKING_CODE = "TRACK123"
private const val NEXT_TRACKING_CODE = "NEXTTRACK"
private const val REMAINING_TRACKING_CODE = "REMAINING"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)
internal class BrandOrderShippingCostRetagTest {
    @MiskTestModule
    val module: Module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>
    @Inject
    private lateinit var integrationHelper: BrandShopifyIntegrationTestHelper
    @Inject
    private lateinit var transactor: Transactor
    @Inject
    private lateinit var clock: TestClock
    @Inject
    private lateinit var jobPublisher: TestJobPublisher
    @Inject
    private lateinit var backfila: Backfila
    @Inject
    private lateinit var tagService: BrandOrderFulfillmentSyncTagService
    @Inject
    private lateinit var statusService: BrandOrderFulfillmentSyncStatusService
    @Inject
    private lateinit var fulfillmentUpdateService: FaireBrandOrderFulfillmentPushService
    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient
    @Inject
    private lateinit var shopifyOrderTagsGraphQLClient: FakeShopifyOrderTagsGraphQLClient
    @Inject
    private lateinit var settingsMutator: SettingsMutator
    @Inject
    private lateinit var settings: Settings

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandsPosTester.togglePushOrderSetting(true)
        transactor.callPrimary { session ->
            val dbLink = session.load(brandsPosTester.getBrandLinkId())
            dbLink.enableShopifyFulfillmentSync()
            session.update(dbLink)
        }
    }

    @ParameterizedTest
    @EnumSource(value = ShopifyFulfillmentSyncSkipReason::class, names = ["VARIABLE_RATE_NO_COST", "FAIRE_FUNDED_FREE_SHIPPING"])
    @Requirement("SCS-18-3", "SCS-18-3-S1")
    fun `manual backfill retags a cost-only failure once without syncing shipments`(reason: ShopifyFulfillmentSyncSkipReason) {
        val fixture = fixture(reason)
        clock.advance(61, TimeUnit.DAYS)

        runBackfill()

        assertRetagged(fixture)
        with(status(fixture)) {
            assertThat(this.status).isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_SHIPPING_COST_NEEDED)
            assertThat(brandCurrency).isEqualTo(CurrencyUnit.USD)
            assertThat(shippingCostNeededShipments.single().trackingNumber).isEqualTo(TRACKING_CODE)
        }
        assertThat(brandFaireInternalClient.getUpdateShipmentsFromShopifyFulfillmentsCalls()).isEmpty()
        assertThat(brandFaireInternalClient.getUpsertShipmentsFromManualSubmissionCalls()).isEmpty()
        val before = status(fixture)

        runBackfill()

        assertThat(status(fixture)).isEqualTo(before)
        assertRetagged(fixture)
    }

    @ParameterizedTest
    @EnumSource(value = ShopifyFulfillmentSyncSkipReason::class, names = ["MIXED_FULFILLMENT_METHODS", "PAYMENT_INITIATED"])
    @Requirement("SCS-18-3", "SCS-18-3-S3")
    fun `manual backfill removes nonactionable skip tags without making a hold`(reason: ShopifyFulfillmentSyncSkipReason) {
        val fixture = fixture(reason)

        runBackfill()

        assertThat(tags(fixture)).doesNotContain(
            BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG,
            BrandOrderFulfillmentSyncTagService.SHIPPING_COST_NEEDED_TAG,
        )
        assertThat(status(fixture).status).isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_INFO_ONLY)
    }

    @ParameterizedTest
    @EnumSource(value = FaireBrandOrderExternalState::class, names = ["CANCELED", "DELIVERED"])
    @Requirement("SCS-18-3", "SCS-18-3-S3")
    fun `local terminal orders lose legacy failure tags without a live read`(state: FaireBrandOrderExternalState) {
        val fixture = fixture(ShopifyFulfillmentSyncSkipReason.VARIABLE_RATE_NO_COST)
        transactor.callPrimary { session ->
            val dbOrder = session.load(fixture.matchId).brand_order
            dbOrder.state = state
            session.update(dbOrder)
        }
        brandFaireInternalClient.getBrandOrderApiFailureException = ApiFailureException(ApiFailure(reason = ApiFailureReason.NETWORK_ERROR))

        runBackfill()

        assertThat(tags(fixture)).doesNotContain(
            BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG,
            BrandOrderFulfillmentSyncTagService.SHIPPING_COST_NEEDED_TAG,
        )
    }

    @Test
    @Requirement("SCS-18-3", "SCS-18-3-S2")
    fun `an error on an order without shipments keeps the failure tag`() {
        val fixture = fixture(reason = null, syncStatus = FulfillmentSyncStatus.ERRORED)

        runBackfill()

        assertThat(tags(fixture)).contains(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)
            .doesNotContain(BrandOrderFulfillmentSyncTagService.SHIPPING_COST_NEEDED_TAG)
    }

    @Test
    @Requirement("SCS-18-3", "SCS-18-3-S4")
    fun `enabling the setting without running the backfill changes no tag or state`() {
        val fixture = fixture(ShopifyFulfillmentSyncSkipReason.VARIABLE_RATE_NO_COST)
        settingsMutator.writeSingleValue(ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014, false)

        settingsMutator.writeSingleValue(ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014, true)

        assertUnchanged(fixture, ShopifyFulfillmentSyncSkipReason.VARIABLE_RATE_NO_COST)
        assertThat(jobPublisher.takePublishedJobs<PushSingleFaireBrandOrderFulfillmentJob>()).isEmpty()
    }

    @Test
    @Requirement("SCS-18-3")
    fun `disabled rollout leaves the cost-only failure unchanged`() {
        val fixture = fixture(ShopifyFulfillmentSyncSkipReason.VARIABLE_RATE_NO_COST)
        settingsMutator.writeSingleValue(ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014, false)

        runBackfill()

        assertUnchanged(fixture, ShopifyFulfillmentSyncSkipReason.VARIABLE_RATE_NO_COST)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    @Requirement("SCS-34-1", "SCS-34-1-S1")
    fun `dry run reports each order action and writes no state tags or jobs`() {
        val costOnly = fixture(ShopifyFulfillmentSyncSkipReason.VARIABLE_RATE_NO_COST)
        val mixed = fixture(ShopifyFulfillmentSyncSkipReason.MIXED_FULFILLMENT_METHODS)
        TestInfoAppender.reset()

        backfila.createDryRun<ShopifyShippingCostEnablementRetagBackfill>(
            parameters = ShopifyShippingCostEnablementRetagBackfill.Params(brandToken = brandsPosTester.brandToken.id),
        ).execute()

        assertUnchanged(costOnly, ShopifyFulfillmentSyncSkipReason.VARIABLE_RATE_NO_COST)
        assertUnchanged(mixed, ShopifyFulfillmentSyncSkipReason.MIXED_FULFILLMENT_METHODS)
        assertThat(jobPublisher.takePublishedJobs<RecalculateBrandFulfillmentSyncTagJob>()).isEmpty()
        val logs = TestInfoAppender.takeEntries().filter { it.message.startsWith("Enablement retag dry run") }
        assertThat(logs).hasSize(2)
        assertThat(logs.map { it.metadata[CustomLogDetails.key("action")] })
            .containsExactlyInAnyOrder("MARK_SHIPPING_COST_NEEDED", "REMOVE_SYNC_FAILED_TAG")
        assertThat(logs).allSatisfy { entry ->
            assertThat(entry.metadata).containsEntry(CustomLogDetails.key("brandToken"), brandsPosTester.brandToken.id)
            assertThat(entry.metadata).containsKeys(CustomLogDetails.key("brandOrderToken"), CustomLogDetails.key("shopifyOrderId"))
        }
        assertThat(logs.single { it.metadata[CustomLogDetails.key("action")] == "REMOVE_SYNC_FAILED_TAG" }.message)
            .isEqualTo("Enablement retag dry run would remove Sync Failed if present")
    }

    @Test
    @Requirement("SCS-18-3")
    fun `all enabled brands includes two enabled brands and excludes a disabled brand`() {
        val first = fixture(ShopifyFulfillmentSyncSkipReason.VARIABLE_RATE_NO_COST)
        val secondTester = anotherBrand()
        val second = fixture(ShopifyFulfillmentSyncSkipReason.VARIABLE_RATE_NO_COST, tester = secondTester)
        val disabledTester = anotherBrand()
        val disabled = fixture(ShopifyFulfillmentSyncSkipReason.VARIABLE_RATE_NO_COST, tester = disabledTester)
        settingsMutator.writeConfiguration(ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014) {
            segments {
                testSegment("disabled") { directValue { false } }
                default { directValue { true } }
            }
        }
        settingsMutator.override(disabledTester.brandToken, ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014, "disabled")

        assertThat(settings.get(disabledTester.brandToken, ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014)).isFalse()
        transactor.callPrimaryReadOnly { session ->
            assertThat(session.load(disabled.matchId).brand_link.faire_brand.token).isEqualTo(disabledTester.brandToken)
        }
        runBackfill(brandToken = null)

        assertRetagged(first)
        assertRetagged(second)
        assertUnchanged(disabled, ShopifyFulfillmentSyncSkipReason.VARIABLE_RATE_NO_COST)
    }

    @Test
    @Requirement("SCS-18-3")
    fun `a brand token limits the backfill to that brand`() {
        val first = fixture(ShopifyFulfillmentSyncSkipReason.VARIABLE_RATE_NO_COST)
        val other = fixture(ShopifyFulfillmentSyncSkipReason.VARIABLE_RATE_NO_COST, tester = anotherBrand())

        runBackfill()

        assertRetagged(first)
        assertUnchanged(other, ShopifyFulfillmentSyncSkipReason.VARIABLE_RATE_NO_COST)
    }

    @Test
    @Requirement("SCS-14-1")
    fun `turning on fulfillment sync does not backfill an already fulfilled Shopify order`() {
        val fixture = fixture(ShopifyFulfillmentSyncSkipReason.VARIABLE_RATE_NO_COST)
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    fulfillmentSyncPreference = FulfillmentSyncPreference.FULFILLMENT_SYNC_OFF,
                ),
            ),
        )
        jobPublisher.clearJobs<PushSingleFaireBrandOrderFulfillmentJob>()
        brandFaireInternalClient.clearUpdateShipmentsFromShopifyFulfillmentsCalls()
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    fulfillmentSyncPreference = FulfillmentSyncPreference.FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE,
                ),
            ),
        )
        assertThat(jobPublisher.takePublishedJobs<PushSingleFaireBrandOrderFulfillmentJob>()).isEmpty()
        assertThat(brandFaireInternalClient.getUpdateShipmentsFromShopifyFulfillmentsCalls()).isEmpty()

        runBackfill()
        assertThat(status(fixture).status).isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_SHIPPING_COST_NEEDED)
        assertRetagged(fixture)
        assertThat(brandFaireInternalClient.getUpdateShipmentsFromShopifyFulfillmentsCalls()).isEmpty()
        assertThat(brandFaireInternalClient.getUpsertShipmentsFromManualSubmissionCalls()).isEmpty()
        assertThat(brandFaireInternalClient.getBrandOrder(fixture.order.token!!.toToken()).brandOrder!!.shipments).isEmpty()

        val posOrderId = updateFulfillment(
            fixture = fixture,
            trackingNumber = NEXT_TRACKING_CODE,
            trackingNumbers = listOf(NEXT_TRACKING_CODE),
            externalUpdatedAt = clock.currentInstant().plusSeconds(1),
        )
        brandFaireInternalClient.updateShipmentsFromShopifyFulfillmentsResponse =
            InternalUpdateShipmentsFromShopifyFulfillmentsResponse(
                skipped = true,
                skipReason = ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED,
            )
        fulfillmentUpdateService.updateFulfillments(posOrderId)
        assertThat(brandFaireInternalClient.getUpdateShipmentsFromShopifyFulfillmentsCalls()).hasSize(1)
        with(brandFaireInternalClient.lastShippingCostSyncRequest!!) {
            assertThat(resolveShippingCost).isTrue()
            assertThat(shipments.single().trackingCode).isEqualTo(NEXT_TRACKING_CODE)
        }
    }

    @Test
    @Requirement("SCS-18-3", "SCS-19-3")
    fun `a partial portal shipment does not exclude another package that still needs a cost`() {
        val fixture = fixture(ShopifyFulfillmentSyncSkipReason.VARIABLE_RATE_NO_COST)
        updateFulfillment(
            fixture = fixture,
            trackingNumber = TRACKING_CODE,
            trackingNumbers = listOf(TRACKING_CODE, REMAINING_TRACKING_CODE),
            externalUpdatedAt = clock.currentInstant(),
        )
        val shipmentToken = Token.generate<SHIPMENT>()
        brandFaireInternalClient.updateOrder(
            fixture.order.copy(
                shipments = listOf(
                    InternalShipment(
                        token = shipmentToken.id,
                        trackingCode = TRACKING_CODE,
                        provider = "USPS",
                    ),
                ),
            ),
        )
        transactor.callPrimary { session ->
            session.save(
                DbFaireBrandShipment(
                    token = shipmentToken,
                    dbBrandOrder = session.load(fixture.matchId).brand_order,
                    trackingCode = TRACKING_CODE,
                    provider = "USPS",
                ),
            )
        }
        runBackfill()
        assertRetagged(fixture)
        assertThat(status(fixture).shippingCostNeededShipments.single().trackingNumber).isEqualTo(REMAINING_TRACKING_CODE)
        assertThat(brandFaireInternalClient.getUpdateShipmentsFromShopifyFulfillmentsCalls()).isEmpty()
    }

    private fun anotherBrand(): BrandsPosTester {
        val token = Token.generate<BRAND>()
        val tester = shopifySalesChannelBrandLinkTesterBuilder.get().brand(token).shopifyStoreId("shop-${token.id}")
            .completeIntegrationOnboarding().buildBrandTester()
        tester.togglePushOrderSetting(true)
        transactor.callPrimary { session ->
            val dbLink = session.load(tester.getBrandLinkId())
            dbLink.enableShopifyFulfillmentSync()
            session.update(dbLink)
        }
        return tester
    }

    private fun updateFulfillment(
        fixture: Fixture,
        trackingNumber: String,
        trackingNumbers: List<String>,
        externalUpdatedAt: Instant,
    ): Id<DbPosOrder> {
        return transactor.callPrimary { session ->
            val dbMatch = session.load(fixture.matchId)
            val dbFulfillment = PosOrderFulfillmentQueries
                .findByPosOrderId(session, dbMatch.brand_link.pos_link.id, dbMatch.pos_order!!.id).single()
            DbPosOrderFulfillment.Factory.update(
                dbFulfillment = dbFulfillment,
                trackingCompany = dbFulfillment.trackingCompany,
                trackingNumber = trackingNumber,
                trackingNumbers = trackingNumbers,
                status = dbFulfillment.status,
                externalUpdatedAt = externalUpdatedAt,
            )
            session.update(dbFulfillment)
            dbMatch.pos_order!!.id
        }
    }

    private fun fixture(
        reason: ShopifyFulfillmentSyncSkipReason?,
        syncStatus: FulfillmentSyncStatus = FulfillmentSyncStatus.SKIPPED,
        tester: BrandsPosTester = brandsPosTester,
    ): Fixture {
        jobPublisher.clearAllJobs()
        jobPublisher.runJobs(shouldRunJobs = true)
        clock.advance(1, TimeUnit.SECONDS)
        val product = integrationHelper.seedFaireProduct(tester.brandToken)
        val order = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                brandToken = tester.brandToken.id,
                state = BrandOrder.State.PROCESSING,
                processingAt = clock.currentTimeMillis(),
                items = listOf(
                    InternalOrderItem(
                        productToken = product.token,
                        productOptionToken = product.options.single().token,
                        quantity = 1,
                        brandPriceCents = 1000,
                    ),
                ),
            ),
        )
        clock.advance(2, TimeUnit.HOURS)
        tester.runFaireBrandPullTasks()
        val shopifyOrder = tester.getShopifyClient().addOrder(ShopifyOrder(id = clock.currentTimeMillis()))
        jobPublisher.runJobs(shouldRunJobs = false)
        val fixture = transactor.callPrimary { session ->
            val dbMatch = FaireBrandOrderMatchQueries.singleOrNullByBrandOrderToken(
                session,
                tester.posLinkId!!,
                order.token!!.toToken<BRAND_ORDER>(),
            )!!
            val dbPosOrder = dbMatch.pos_order ?: run {
                val now = clock.currentInstant()
                if (dbMatch.sync_state == DbFaireBrandOrderMatch.SyncState.START ||
                    dbMatch.sync_state == DbFaireBrandOrderMatch.SyncState.NOT_READY_FOR_CREATE
                ) {
                    dbMatch.syncStateManager.readyForCreate()
                }
                if (dbMatch.sync_state == DbFaireBrandOrderMatch.SyncState.READY_FOR_CREATE) dbMatch.syncStateManager.preSend(now)
                if (dbMatch.sync_state == DbFaireBrandOrderMatch.SyncState.PRE_SEND ||
                    dbMatch.sync_state == DbFaireBrandOrderMatch.SyncState.CREATE_MAYBE_FAILED
                ) {
                    dbMatch.syncStateManager.createSucceeded(now)
                }
                val dbNewPosOrder = DbPosOrder(tester.posLinkId!!, shopifyOrder.id!!.toString(), now)
                dbNewPosOrder.external_updated_at = now
                dbNewPosOrder.transientJson = "{}"
                session.save(dbNewPosOrder)
                dbMatch.syncStateManager.posOrderCreatePersisted(dbNewPosOrder)
                session.update(dbMatch)
                dbNewPosOrder
            }
            DbPosOrderFulfillment.Factory.create(
                session = session,
                posLink = session.load<DbPosLink>(tester.posLinkId!!),
                posOrder = dbPosOrder,
                externalId = "retag-fulfillment-${dbPosOrder.external_id}",
                trackingCompany = "USPS",
                trackingNumber = TRACKING_CODE,
                trackingNumbers = listOf(TRACKING_CODE),
                status = PosOrderFulfillmentStatus.SUCCESS,
                externalUpdatedAt = clock.currentInstant(),
            )
            session.save(
                DbBrandOrderFulfillmentSyncStatus.create(
                    brandOrderMatchId = dbMatch.id,
                    fulfillmentSyncStatus = syncStatus,
                    fulfillmentSyncSkipReason = reason,
                ),
            )
            Fixture(order, dbMatch.id, dbPosOrder.external_id.toLong())
        }
        settingsMutator.writeSingleValue(ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014, false)
        tagService.recalculateTag(fixture.matchId)
        settingsMutator.writeSingleValue(ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014, true)
        jobPublisher.clearJobs<RecalculateBrandFulfillmentSyncTagJob>()
        assertThat(tags(fixture)).contains(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)
        jobPublisher.clearJobs<PushSingleFaireBrandOrderFulfillmentJob>()
        return fixture
    }

    private fun runBackfill(brandToken: String? = brandsPosTester.brandToken.id) {
        backfila.createWetRun<ShopifyShippingCostEnablementRetagBackfill>(
            parameters = ShopifyShippingCostEnablementRetagBackfill.Params(brandToken = brandToken),
        ).execute()
        if (jobPublisher.publishedJobsCount<RecalculateBrandFulfillmentSyncTagJob>() > 0) {
            jobPublisher.processJobsOfType<RecalculateBrandFulfillmentSyncTagJob>()
        }
    }

    private fun tags(fixture: Fixture): Set<String> {
        val merchantId = transactor.callPrimaryReadOnly { session ->
            session.load(fixture.matchId).brand_link.pos_link.credentialsOrNull()!!.merchantId
        }
        return shopifyOrderTagsGraphQLClient.getTagsForOrder(merchantId, fixture.externalId)
    }

    private fun status(fixture: Fixture): GetPosOrderFulfillmentSyncStatusResponse = brandsPosTester.inBrandLinkScope {
        statusService.getStatus(fixture.externalId.toString())
    }

    private fun assertRetagged(fixture: Fixture) {
        assertThat(tags(fixture)).contains(BrandOrderFulfillmentSyncTagService.SHIPPING_COST_NEEDED_TAG)
            .doesNotContain(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)
    }

    private fun assertUnchanged(fixture: Fixture, reason: ShopifyFulfillmentSyncSkipReason) {
        assertThat(tags(fixture)).contains(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)
            .doesNotContain(BrandOrderFulfillmentSyncTagService.SHIPPING_COST_NEEDED_TAG)
        transactor.callPrimaryReadOnly { session ->
            val dbStatus = BrandOrderFulfillmentSyncStatusQueries.singleOrNullByBrandOrderMatchId(session, fixture.matchId)!!
            with(dbStatus) {
                assertThat(fulfillmentSyncStatus).isEqualTo(FulfillmentSyncStatus.SKIPPED)
                assertThat(fulfillmentSyncSkipReason).isEqualTo(reason)
            }
        }
    }

    private data class Fixture(
        val order: InternalBrandOrder,
        val matchId: Id<DbFaireBrandOrderMatch>,
        val externalId: Long,
    )
}
