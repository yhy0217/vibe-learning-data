package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.api.isBadRequest
import com.faire.api.isInstanceOf
import com.faire.capabilities.TestCapabilitiesModule
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.misk.authentication.FaireAuthModule
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.load
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.FaireMoney
import com.faire.proto.shopify.ShopifyOrder
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.retailers.internal_service.ShopifyFulfillmentSyncSkipReason
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.PosOrderFulfillmentStatus
import com.faire.shop_integration.PosOrderFulfillmentSyncShipment
import com.faire.shop_integration.PosOrderFulfillmentSyncStatus
import com.faire.shop_integration.PosOrderFulfillmentSyncSubmitRequest
import com.faire.shop_integration.authentication.shopify.BrandsShopifyAuthenticationModule
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.FaireBrandOrderQueries
import com.faire.shop_integration.faire.brand.order_match.BrandOrderFulfillmentSyncStatusQueries
import com.faire.shop_integration.faire.brand.order_match.DbBrandOrderFulfillmentSyncStatus
import com.faire.shop_integration.faire.brand.order_match.DbBrandOrderFulfillmentSyncStatus.FulfillmentSyncStatus
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.CREATE_SUCCEEDED
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatchTable
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import com.faire.shop_integration.faire.brand.order_match.TestBrandOrderMatchAdvancer
import com.faire.shop_integration.faire.brand.sync.brandorder.metrics.ShippingCostNeededLeftMetric
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosOrder
import com.faire.shop_integration.syncpos.common.persistence.DbPosOrderFulfillment
import com.faire.shop_integration.syncpos.shopify.ShopifyDbPosOrderPersistor
import com.faire.shop_integration.web.WebConstants
import com.faire.test.Requirement
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.PosTestDefaults
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyOrderTagsGraphQLClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.gson.Gson
import com.google.inject.Module
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.exceptions.BadRequestException
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.jetty.JettyService
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.assertj.core.api.AbstractThrowableAssert
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private const val DEFAULT_CARRIER = "USPS"
private const val DEFAULT_TRACKING_NUMBER = "9400111899223861935018"
private const val DEFAULT_SHIPMENT_AMOUNT_CENTS = 1500L
private const val SECOND_TRACKING_NUMBER = "SECOND_COST_PACKAGE"
private const val MAX_SHIPMENT_COST_CENTS = 1_000_000L

@MiskTest(startService = true)
@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)
internal class FaireBrandOrderFulfillmentSubmitServiceTest {
    @MiskTestModule
    val module: Module = object : KAbstractModule() {
        override fun configure() {
            install(Modules.override(BrandsShopifyAuthenticationModule()).with(TestBrandsShopifyModule()))
            install(FaireAuthModule())
            install(TestCapabilitiesModule)
        }
    }

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyDbPosOrderPersistor: ShopifyDbPosOrderPersistor

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandOrderMatchAdvancer: TestBrandOrderMatchAdvancer

    @Inject
    private lateinit var submitService: FaireBrandOrderFulfillmentSubmitService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var statusService: BrandOrderFulfillmentSyncStatusService

    @Inject
    private lateinit var jettyService: JettyService

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var shopifyOrderTagsGraphQLClient: FakeShopifyOrderTagsGraphQLClient

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        jobPublisher.runJobs(shouldRunJobs = false)
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandFaireInternalClient.clearUpsertShipmentsFromManualSubmissionCalls()
    }

    @Test
    fun `happy path - valid order match submits shipments to monolith`() {
        val brandOrder = setupMatchedOrder(shopifyOrderId = 7001L)
        jobPublisher.clearJobs<RecalculateBrandFulfillmentSyncTagJob>()

        submitManualFulfillmentInScope(shopifyOrderId = 7001L)

        assertThat(jobPublisher.takePublishedJobs<RecalculateBrandFulfillmentSyncTagJob>()).hasSize(1)
        val calls = brandFaireInternalClient.getUpsertShipmentsFromManualSubmissionCalls()
        assertThat(calls).hasSize(1)
        assertThat(calls.single().first).isEqualTo(brandOrderToken(brandOrder))
        val submittedShipments = calls.single().second
        assertThat(submittedShipments).hasSize(1)
        assertThat(submittedShipments[0].trackingCode).isEqualTo(DEFAULT_TRACKING_NUMBER)
        assertThat(submittedShipments[0].provider).isEqualTo(DEFAULT_CARRIER)
        assertThat(submittedShipments[0].brandPrice!!.amountCents).isEqualTo(DEFAULT_SHIPMENT_AMOUNT_CENTS)
        assertThat(submittedShipments[0].brandPrice!!.currency).isEqualTo("USD")
    }

    @Test
    @Requirement("SCS-1-2")
    fun `manual submission succeeds while Shopify tagging is unavailable and removes the failure tag asynchronously`() {
        settingsMutator.writeSingleValue(ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014, false)
        val brandOrder = setupMatchedOrder(shopifyOrderId = 7007L)
        val brandOrderToken = brandOrderToken(brandOrder)

        persistSyncStatus(
            brandOrderToken = brandOrderToken,
            status = FulfillmentSyncStatus.SKIPPED,
            skipReason = ShopifyFulfillmentSyncSkipReason.VARIABLE_RATE_NO_COST,
        )
        processFulfillmentSyncTagJobs()
        assertFailureTagPresent(shopifyOrderId = 7007L)
        jobPublisher.runJobs(shouldRunJobs = false)
        jobPublisher.clearJobs<RecalculateBrandFulfillmentSyncTagJob>()
        shopifyOrderTagsGraphQLClient.throwOnOrderTagRequest = RuntimeException("Shopify tagging unavailable")

        submitManualFulfillmentInScope(shopifyOrderId = 7007L)
        val jobs = jobPublisher.takePublishedJobs<RecalculateBrandFulfillmentSyncTagJob>()
        assertThat(jobs).hasSize(1)
        val brandOrderMatchId = transactor.callPrimaryReadOnly { session ->
            findOrderMatch(session, brandOrderToken).id
        }
        assertThat(jobs.single().brandOrderMatchId).isEqualTo(brandOrderMatchId)
        shopifyOrderTagsGraphQLClient.throwOnOrderTagRequest = null
        jobPublisher.publish(jobs.single())
        processFulfillmentSyncTagJobs()
        assertFailureTagAbsent(shopifyOrderId = 7007L)

        assertSyncStatus(
            brandOrderToken = brandOrderToken,
            status = FulfillmentSyncStatus.MANUAL_RESOLVED,
            skipReason = null,
        )
    }

    @Test
    fun `happy path - custom carrier routes to brandProvidedShippingProviderName`() {
        setupMatchedOrder(shopifyOrderId = 7005L)

        submitManualFulfillmentInScope(
            shopifyOrderId = 7005L,
            request = manualSubmissionRequest(
                carrier = "AcmeShipping",
                trackingNumber = "ACME-001",
            ),
        )

        val submitted = brandFaireInternalClient.getUpsertShipmentsFromManualSubmissionCalls().single().second.single()
        assertThat(submitted.provider).isNull()
        assertThat(submitted.brandProvidedShippingProviderName).isEqualTo("AcmeShipping")
    }

    @Test
    fun `not a Faire order - external ID not found returns bad request`() {
        assertSubmitManualFulfillmentThrows(shopifyOrderExternalId = "999999999") {
            isInstanceOf(BadRequestException::class.java)
                .hasMessageContaining("Order not found or not a Faire order")
        }

        assertThat(brandFaireInternalClient.getUpsertShipmentsFromManualSubmissionCalls()).isEmpty()
    }

    @Test
    fun `order match not found for pos order returns bad request`() {
        transactor.callPrimary { session ->
            createAndPersistShopifyOrder(session = session, orderId = 7002L)
        }

        assertSubmitManualFulfillmentThrows(shopifyOrderExternalId = "7002") {
            isInstanceOf(BadRequestException::class.java)
                .hasMessageContaining("Order not found or not a Faire order")
        }

        assertThat(brandFaireInternalClient.getUpsertShipmentsFromManualSubmissionCalls()).isEmpty()
    }

    @Test
    fun `monolith 400 rejection propagates as BadRequestException`() {
        setupMatchedOrder(shopifyOrderId = 7003L)

        brandFaireInternalClient.upsertShipmentsFromManualSubmissionApiFailureException = ApiFailureException(
            ApiFailure(
                requestMethod = "POST",
                requestUrl = "/internal/brand-orders/{brand_order_token}/shipments/upsert-from-manual-submission",
                message = "Order is in a terminal state and cannot receive shipments",
                reason = ApiFailureReason.BAD_REQUEST,
                httpBody = """{"message":"Order is in a terminal state and cannot receive shipments","field_":null}""",
                httpCode = 400,
            ),
        )

        assertSubmitManualFulfillmentThrows(shopifyOrderExternalId = "7003") {
            isInstanceOf(BadRequestException::class.java)
                .hasMessage("Order is in a terminal state and cannot receive shipments")
                .hasMessageNotContaining("field_")
        }
    }

    @Test
    fun `monolith 5xx error propagates as ApiFailureException`() {
        setupMatchedOrder(shopifyOrderId = 7004L)

        brandFaireInternalClient.upsertShipmentsFromManualSubmissionApiFailureException = ApiFailureException(
            ApiFailure(
                requestMethod = "POST",
                requestUrl = "/internal/brand-orders/{brand_order_token}/shipments/upsert-from-manual-submission",
                message = "Internal server error",
                reason = ApiFailureReason.INTERNAL_SERVER_ERROR,
                httpCode = 500,
            ),
        )

        assertSubmitManualFulfillmentThrows(shopifyOrderExternalId = "7004") {
            isInstanceOf(ApiFailureException::class.java)
        }
    }

    private fun setupMatchedOrder(shopifyOrderId: Long): InternalBrandOrder {
        val brandOrder = createTestBrandOrder()
        val dbPosOrder = transactor.callPrimary { session ->
            createAndPersistShopifyOrder(session = session, orderId = shopifyOrderId)
        }
        setupOrderMatchWithPosOrder(brandOrderToken(brandOrder), dbPosOrder.id)
        return brandOrder
    }

    @Test
    @Requirement("SCS-20-2", "SCS-17-2", "SCS-24-1", "SCS-35-2", "SCS-35-2-S2")
    fun `cost needed accepts zero and maximum for all new packages and records submitted state`() {
        val shopifyOrderId = 7801L
        val order = setupCostNeededOrder(shopifyOrderId)
        processFulfillmentSyncTagJobs()
        assertShippingCostNeededTagPresent(shopifyOrderId)
        brandFaireInternalClient.getBrandOrderApiFailureException = ApiFailureException(
            ApiFailure(reason = ApiFailureReason.INTERNAL_SERVER_ERROR, httpCode = 500),
        )
        val primary = manualSubmissionRequest(amountCents = 0L).shipments.single()
        val request = PosOrderFulfillmentSyncSubmitRequest(
            shipments = listOf(
                primary,
                primary.copy(
                    trackingNumber = SECOND_TRACKING_NUMBER,
                    brandPrice = FaireMoney(amountCents = MAX_SHIPMENT_COST_CENTS, currency = "USD"),
                ),
            ),
        )
        submitManualFulfillmentInScope(shopifyOrderId, request)
        assertSyncStatus(brandOrderToken(order), FulfillmentSyncStatus.MANUAL_RESOLVED, null)
        assertThatMetric(ShippingCostNeededLeftMetric)
            .withLabels(ShippingCostNeededLeftMetric.Labels.HOW withValue ShippingCostNeededLeftMetric.How.FORM)
            .hasCountOf(1)
        assertThat(brandFaireInternalClient.getUpsertShipmentsFromManualSubmissionCalls().single().second.map { it.brandPrice!!.amountCents })
            .containsExactlyInAnyOrder(0L, MAX_SHIPMENT_COST_CENTS)
        processFulfillmentSyncTagJobs()
        assertShippingCostNeededTagAbsent(shopifyOrderId)
    }

    @Test
    @Requirement("SCS-21-2")
    fun `cost needed rejects incomplete negative wrong currency and duplicate costs before Orders submission`() {
        val order = setupCostNeededOrder(7802L)
        val primary = manualSubmissionRequest().shipments.single()
        val secondary = primary.copy(trackingNumber = SECOND_TRACKING_NUMBER)
        val invalidRequests = listOf(
            PosOrderFulfillmentSyncSubmitRequest(),
            PosOrderFulfillmentSyncSubmitRequest(shipments = listOf(primary)),
            PosOrderFulfillmentSyncSubmitRequest(shipments = listOf(primary.copy(brandPrice = null), secondary)),
            PosOrderFulfillmentSyncSubmitRequest(
                shipments = listOf(primary.copy(brandPrice = FaireMoney(currency = "USD")), secondary),
            ),
            PosOrderFulfillmentSyncSubmitRequest(
                shipments = listOf(primary.copy(brandPrice = FaireMoney(amountCents = -1L, currency = "USD")), secondary),
            ),
            PosOrderFulfillmentSyncSubmitRequest(
                shipments = listOf(primary.copy(brandPrice = FaireMoney(amountCents = 1500L, currency = "EUR")), secondary),
            ),
            PosOrderFulfillmentSyncSubmitRequest(shipments = listOf(primary, primary, secondary)),
        )
        assertThat(invalidRequests).allSatisfy { request ->
            brandsPosTester.inBrandLinkScope {
                assertThatThrownBy { submitService.submitManualFulfillment("7802", request) }
                    .isBadRequest("Every new shipment must have a nonnegative cost in the order currency")
            }
        }
        assertThat(brandFaireInternalClient.getUpsertShipmentsFromManualSubmissionCalls()).isEmpty()
        assertSyncStatus(
            brandOrderToken(order),
            FulfillmentSyncStatus.SKIPPED,
            ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED,
        )
    }

    @Test
    @Requirement("SCS-32-1")
    fun `Orders rejection preserves the cost hold and passes through the message`() {
        val order = setupCostNeededOrder(7803L)
        val primary = manualSubmissionRequest().shipments.single()
        val request = PosOrderFulfillmentSyncSubmitRequest(
            shipments = listOf(primary, primary.copy(trackingNumber = SECOND_TRACKING_NUMBER)),
        )
        val failure = ApiFailure(
            requestMethod = "POST",
            requestUrl = "/internal/brand-orders/{brand_order_token}/shipments/upsert-from-manual-submission",
            message = "Shipping cost entered exceeds the maximum allowed label cost.",
            reason = ApiFailureReason.BAD_REQUEST,
            httpCode = 400,
        )
        brandFaireInternalClient.upsertShipmentsFromManualSubmissionApiFailureException = ApiFailureException(failure)
        assertSubmitManualFulfillmentThrows("7803", request) {
            isInstanceOf<BadRequestException>().hasMessage(failure.message!!)
        }
        val httpRequest = Request.Builder()
            .url(
                jettyService.httpServerUrl.newBuilder()
                    .encodedPath("${WebConstants.SHOPIFY_SALES_CHANNEL_PATH}/orders/7803/order-fulfillment/submit")
                    .build(),
            )
            .post(gson.toJson(request).toRequestBody("application/json".toMediaType()))
            .build()
        OkHttpClient().newCall(httpRequest).execute().use { response ->
            assertThat(response.code).isEqualTo(400)
            assertThat(response.body.string()).isEqualTo(failure.message)
        }
        brandsPosTester.inBrandLinkScope {
            assertThat(statusService.getStatus("7803").status)
                .isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_SHIPPING_COST_NEEDED)
        }
        assertThat(brandFaireInternalClient.getUpsertShipmentsFromManualSubmissionCalls()).isEmpty()
        assertSyncStatus(
            brandOrderToken(order),
            FulfillmentSyncStatus.SKIPPED,
            ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED,
        )
    }

    private fun setupCostNeededOrder(shopifyOrderId: Long): InternalBrandOrder {
        val order = setupMatchedOrder(shopifyOrderId)
        transactor.callPrimary { session ->
            val dbMatch = findOrderMatch(session, brandOrderToken(order))
            val dbPosOrder = dbMatch.pos_order!!
            DbPosOrderFulfillment.Factory.create(
                session = session,
                posLink = dbPosOrder.pos_link,
                posOrder = dbPosOrder,
                externalId = "cost-needed-fulfillment",
                trackingCompany = DEFAULT_CARRIER,
                trackingNumber = DEFAULT_TRACKING_NUMBER,
                trackingNumbers = listOf(DEFAULT_TRACKING_NUMBER, SECOND_TRACKING_NUMBER),
                status = PosOrderFulfillmentStatus.SUCCESS,
                externalUpdatedAt = clock.currentInstant(),
            )
        }
        persistSyncStatus(
            brandOrderToken(order),
            FulfillmentSyncStatus.SKIPPED,
            ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED,
        )
        return order
    }

    private fun manualSubmissionRequest(
        carrier: String = DEFAULT_CARRIER,
        trackingNumber: String = DEFAULT_TRACKING_NUMBER,
        amountCents: Long = DEFAULT_SHIPMENT_AMOUNT_CENTS,
    ): PosOrderFulfillmentSyncSubmitRequest {
        return PosOrderFulfillmentSyncSubmitRequest(
            shipments = listOf(
                PosOrderFulfillmentSyncShipment(
                    carrier = carrier,
                    trackingNumber = trackingNumber,
                    brandPrice = FaireMoney(amountCents = amountCents, currency = "USD"),
                ),
            ),
        )
    }

    private fun submitManualFulfillmentInScope(
        shopifyOrderId: Long,
        request: PosOrderFulfillmentSyncSubmitRequest = manualSubmissionRequest(),
    ) {
        brandsPosTester.inBrandLinkScope {
            submitService.submitManualFulfillment(shopifyOrderId.toString(), request)
        }
    }

    private inline fun assertSubmitManualFulfillmentThrows(
        shopifyOrderExternalId: String,
        request: PosOrderFulfillmentSyncSubmitRequest = manualSubmissionRequest(),
        crossinline assertions: AbstractThrowableAssert<*, *>.() -> Unit,
    ) {
        brandsPosTester.inBrandLinkScope {
            assertThatThrownBy {
                submitService.submitManualFulfillment(shopifyOrderExternalId, request)
            }.assertions()
        }
    }

    private fun persistSyncStatus(
        brandOrderToken: Token<BRAND_ORDER>,
        status: FulfillmentSyncStatus,
        skipReason: ShopifyFulfillmentSyncSkipReason? = null,
    ) {
        transactor.callPrimary { session ->
            val orderMatch = findOrderMatch(session, brandOrderToken)
            session.save(
                DbBrandOrderFulfillmentSyncStatus.create(
                    brandOrderMatchId = orderMatch.id,
                    fulfillmentSyncStatus = status,
                    fulfillmentSyncSkipReason = skipReason,
                ),
            )
        }
    }

    private fun assertSyncStatus(
        brandOrderToken: Token<BRAND_ORDER>,
        status: FulfillmentSyncStatus,
        skipReason: ShopifyFulfillmentSyncSkipReason?,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val syncStatus = BrandOrderFulfillmentSyncStatusQueries.singleOrNullByBrandOrderMatchId(
                session = session,
                brandOrderMatchId = findOrderMatch(session, brandOrderToken).id,
            )
            assertThat(syncStatus).isNotNull()
            assertThat(syncStatus!!.fulfillmentSyncStatus).isEqualTo(status)
            assertThat(syncStatus.fulfillmentSyncSkipReason).isEqualTo(skipReason)
        }
    }

    private fun processFulfillmentSyncTagJobs() {
        jobPublisher.processJobsOfType<RecalculateBrandFulfillmentSyncTagJob>()
    }

    private fun assertFailureTagPresent(shopifyOrderId: Long) {
        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, shopifyOrderId))
            .contains(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)
    }

    private fun assertFailureTagAbsent(shopifyOrderId: Long) {
        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, shopifyOrderId))
            .doesNotContain(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)
    }

    private fun assertShippingCostNeededTagPresent(shopifyOrderId: Long) {
        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, shopifyOrderId))
            .contains(BrandOrderFulfillmentSyncTagService.SHIPPING_COST_NEEDED_TAG)
    }

    private fun assertShippingCostNeededTagAbsent(shopifyOrderId: Long) {
        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(PosTestDefaults.MERCHANT_ID, shopifyOrderId))
            .doesNotContain(BrandOrderFulfillmentSyncTagService.SHIPPING_COST_NEEDED_TAG)
    }

    private fun brandOrderToken(brandOrder: InternalBrandOrder): Token<BRAND_ORDER> {
        return brandOrder.token!!.toToken()
    }

    private fun findOrderMatch(
        session: ReadSession,
        brandOrderToken: Token<BRAND_ORDER>,
    ) = session.createYawnCriteria(DbFaireBrandOrderMatchTable)
        .list()
        .first { it.brand_order.token == brandOrderToken }

    private fun createTestBrandOrder(): InternalBrandOrder {
        val product = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        val productOption = product.options.single()

        return brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                state = BrandOrder.State.PROCESSING,
                processingAt = clock.currentTimeMillis(),
                items = listOf(
                    InternalOrderItem(
                        productToken = product.token!!,
                        productOptionToken = productOption.token!!,
                        quantity = 1,
                        brandPriceCents = 1000L,
                    ),
                ),
            ),
        )
    }

    private fun createAndPersistShopifyOrder(
        session: WriteSession,
        orderId: Long,
    ): DbPosOrder {
        val order = shopifyClient.addOrder(ShopifyOrder(id = orderId))
        val dbPosLink = session.load<DbPosLink>(brandsPosTester.posLinkId!!)
        return shopifyDbPosOrderPersistor.createShopifyOrder(session, dbPosLink.id, order)
    }

    private fun setupOrderMatchWithPosOrder(
        brandOrderToken: Token<BRAND_ORDER>,
        dbPosOrderId: Id<DbPosOrder>,
    ) {
        brandsPosTester.runFaireBrandPullTasks()

        brandOrderMatchAdvancer.advanceOrderMatchTo(
            finalSyncState = CREATE_SUCCEEDED,
            orderToken = brandOrderToken.id,
            posLinkId = brandsPosTester.posLinkId!!,
        )

        transactor.callPrimary { session ->
            val dbPosOrder = session.load<DbPosOrder>(dbPosOrderId)
            val dbFaireBrandOrder = FaireBrandOrderQueries.findByTokenOrNull(
                session = session,
                token = brandOrderToken,
            ) ?: throw IllegalStateException("Brand order not found in database")
            val dbBrandLink = session.load<DbBrandLink>(brandsPosTester.getBrandLinkId())

            val orderMatch = FaireBrandOrderMatchQueries.singleOrNullByBrandOrderId(
                session = session,
                brandLinkId = dbBrandLink.id,
                brandOrderId = dbFaireBrandOrder.id,
            ) ?: throw IllegalStateException("Order match not found")

            if (orderMatch.posDraftOrder == null &&
                (orderMatch.pos_order == null || orderMatch.pos_order!!.id != dbPosOrder.id)
            ) {
                require(orderMatch.sync_state == CREATE_SUCCEEDED) {
                    "Order match must be in CREATE_SUCCEEDED state to link pos order"
                }
                orderMatch.syncStateManager.posOrderCreatePersisted(dbPosOrder)
            }
        }
    }
}
