package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.proto.data.BrandOrder
import com.faire.proto.shopify.ShopifyFulfillment
import com.faire.proto.shopify.ShopifyOrder
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.retailers.internal_service.InternalUpdateShipmentsFromShopifyFulfillmentsResponse
import com.faire.retailers.internal_service.ShopifyFulfillmentSyncSkipReason
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting
import com.faire.shipments.ShipmentCarrier
import com.faire.shop_integration.FulfillmentSyncPreference
import com.faire.shop_integration.PosOrderFulfillmentSyncStatus
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.FaireBrandOrderQueries
import com.faire.shop_integration.faire.brand.order_match.BrandOrderFulfillmentSyncStatusQueries
import com.faire.shop_integration.faire.brand.order_match.DbBrandOrderFulfillmentSyncStatus.FulfillmentSyncStatus
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.CREATE_SUCCEEDED
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import com.faire.shop_integration.faire.brand.order_match.TestBrandOrderMatchAdvancer
import com.faire.shop_integration.faire.brand.sync.brandorder.metrics.ShippingCostNeededEnteredMetric
import com.faire.shop_integration.faire.brand.sync.brandorder.metrics.ShippingCostNeededLeftMetric
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosOrder
import com.faire.shop_integration.syncpos.shopify.ShopifyDbPosOrderPersistor
import com.faire.shop_integration.syncpos.shopify.ShopifyFulfillmentStatus
import com.faire.test.LogLevel
import com.faire.test.Requirement
import com.faire.test.WithLogLevel
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyOrderTagsGraphQLClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Module
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private const val SHIPPING_COST_ORDER_ID = 88001L
private const val SHIPPING_COST_TRACKING_CODE = "SHIPPING_COST_TRACK"
private const val NEW_SHIPPING_COST_TRACKING_CODE = "NEW_TRACK"

@MiskTest(startService = true)
@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)
internal class FaireBrandOrderFulfillmentPushServiceTest {
    @MiskTestModule
    val module: Module = TestBrandsShopifyModule()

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
    private lateinit var fulfillmentUpdateService: FaireBrandOrderFulfillmentPushService
    @Inject
    private lateinit var shopifyOrderTagsGraphQLClient: FakeShopifyOrderTagsGraphQLClient
    @Inject
    private lateinit var settingsMutator: SettingsMutator
    @Inject
    private lateinit var tagService: BrandOrderFulfillmentSyncTagService
    @Inject
    private lateinit var statusService: BrandOrderFulfillmentSyncStatusService

    private lateinit var brandsPosTester: BrandsPosTester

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
    }

    @Test
    @Requirement("SCS-14-1")
    fun `enabling fulfillment sync does not read or push already fulfilled orders`() {
        val posOrderId = createShippingCostFixture()
        transactor.callPrimary { session ->
            val dbLink = session.load(brandsPosTester.getBrandLinkId())
            dbLink.updateFulfillmentSyncPreference(FulfillmentSyncPreference.FULFILLMENT_SYNC_OFF)
            session.update(dbLink)
        }
        brandFaireInternalClient.clearUpdateShipmentsFromShopifyFulfillmentsCalls()
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    fulfillmentSyncPreference = FulfillmentSyncPreference.FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE,
                ),
            ),
        )
        assertThat(brandFaireInternalClient.getUpdateShipmentsFromShopifyFulfillmentsCalls()).isEmpty()
        fulfillmentUpdateService.updateFulfillments(posOrderId)
        assertThat(brandFaireInternalClient.getUpdateShipmentsFromShopifyFulfillmentsCalls()).hasSize(1)
    }

    @Test
    fun `service succeeds when order exists with fulfillments persisted and order match exists`() {
        val brandOrder = createTestProductAndBrandOrder()
        val orderId = 6004L

        val dbPosOrder = transactor.callPrimary { session ->
            createAndPersistShopifyOrder(
                session = session,
                orderId = orderId,
                fulfillments = listOf(
                    ShopifyFulfillment(
                        id = 4004L,
                        trackingCompany = "USPS",
                        trackingNumber = "9999999999",
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                    ),
                ),
            )
        }

        setupOrderMatchWithPosOrder(brandOrder.token!!.toToken<BRAND_ORDER>(), dbPosOrder.id)

        val result = fulfillmentUpdateService.updateFulfillments(dbPosOrder.id)

        assertThat(result).isInstanceOf(FaireBrandOrderFulfillmentPushService.UpdateFulfillmentsResult.Success::class.java)

        val updatedBrandOrder = brandFaireInternalClient.getBrandOrder(brandOrder.token!!.toToken<BRAND_ORDER>()).brandOrder!!
        assertThat(updatedBrandOrder.shipments).hasSize(1)
        assertThat(updatedBrandOrder.shipments[0].trackingCode).isEqualTo("9999999999")
        assertThat(updatedBrandOrder.shipments[0].provider).isEqualTo(ShipmentCarrier.USPS.name)
        assertThat(updatedBrandOrder.shipments[0].brandProvidedShippingProviderName).isNull()
    }

    @Test
    fun `service maps different carrier types correctly`() {
        val brandOrder = createTestProductAndBrandOrder()
        val orderId = 6005L

        val dbPosOrder = transactor.callPrimary { session ->
            createAndPersistShopifyOrder(
                session = session,
                orderId = orderId,
                fulfillments = listOf(
                    ShopifyFulfillment(
                        id = 4005L,
                        trackingCompany = "FedEx",
                        trackingNumber = "FEDEX123",
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                    ),
                    ShopifyFulfillment(
                        id = 4006L,
                        trackingCompany = "DHL Express",
                        trackingNumber = "DHL123",
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                    ),
                    ShopifyFulfillment(
                        id = 4007L,
                        trackingCompany = "Canada Post",
                        trackingNumber = "CANADA123",
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                    ),
                ),
            )
        }

        setupOrderMatchWithPosOrder(brandOrder.token!!.toToken<BRAND_ORDER>(), dbPosOrder.id)

        val result = fulfillmentUpdateService.updateFulfillments(dbPosOrder.id)

        assertThat(result).isInstanceOf(FaireBrandOrderFulfillmentPushService.UpdateFulfillmentsResult.Success::class.java)

        val updatedBrandOrder = brandFaireInternalClient.getBrandOrder(brandOrder.token!!.toToken<BRAND_ORDER>()).brandOrder!!
        assertThat(updatedBrandOrder.shipments).hasSize(3)
        assertThat(updatedBrandOrder.shipments.map { it.trackingCode }).containsExactlyInAnyOrder("FEDEX123", "DHL123", "CANADA123")
        assertThat(updatedBrandOrder.shipments.first { it.trackingCode == "FEDEX123" }.provider).isEqualTo(ShipmentCarrier.FEDEX.name)
        assertThat(updatedBrandOrder.shipments.first { it.trackingCode == "DHL123" }.provider).isEqualTo(ShipmentCarrier.DHL_EXPRESS.name)
        assertThat(updatedBrandOrder.shipments.first { it.trackingCode == "CANADA123" }.provider).isEqualTo(ShipmentCarrier.CANADA_POST.name)
    }

    @Test
    fun `service handles unmapped carriers by setting brandProvidedShippingProviderName`() {
        val brandOrder = createTestProductAndBrandOrder()
        val orderId = 6006L

        val dbPosOrder = transactor.callPrimary { session ->
            createAndPersistShopifyOrder(
                session = session,
                orderId = orderId,
                fulfillments = listOf(
                    ShopifyFulfillment(
                        id = 4008L,
                        trackingCompany = "Custom Carrier XYZ",
                        trackingNumber = "CUSTOM123",
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                    ),
                ),
            )
        }

        setupOrderMatchWithPosOrder(brandOrder.token!!.toToken<BRAND_ORDER>(), dbPosOrder.id)

        val result = fulfillmentUpdateService.updateFulfillments(dbPosOrder.id)

        assertThat(result).isInstanceOf(FaireBrandOrderFulfillmentPushService.UpdateFulfillmentsResult.Success::class.java)

        val updatedBrandOrder = brandFaireInternalClient.getBrandOrder(brandOrder.token!!.toToken<BRAND_ORDER>()).brandOrder!!
        assertThat(updatedBrandOrder.shipments).hasSize(1)
        assertThat(updatedBrandOrder.shipments[0].trackingCode).isEqualTo("CUSTOM123")
        assertThat(updatedBrandOrder.shipments[0].provider).isNull()
        assertThat(updatedBrandOrder.shipments[0].brandProvidedShippingProviderName).isEqualTo("Custom Carrier XYZ")
    }

    @Test
    fun `service returns skip when no order match exists`() {
        val orderId = 6007L

        val dbPosOrder = transactor.callPrimary { session ->
            createAndPersistShopifyOrder(
                session = session,
                orderId = orderId,
                fulfillments = listOf(
                    ShopifyFulfillment(
                        id = 4009L,
                        trackingCompany = "USPS",
                        trackingNumber = "1234567890",
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                    ),
                ),
            )
        }

        val result = fulfillmentUpdateService.updateFulfillments(dbPosOrder.id)

        assertThat(result).isInstanceOf(FaireBrandOrderFulfillmentPushService.UpdateFulfillmentsResult.Skip::class.java)
        assertThat((result as FaireBrandOrderFulfillmentPushService.UpdateFulfillmentsResult.Skip).message)
            .isEqualTo("No order match found for pos order - cannot sync fulfillments")
    }

    @Test
    fun `service returns skip when no fulfillments exist`() {
        val brandOrder = createTestProductAndBrandOrder()
        val orderId = 6008L

        val dbPosOrder = transactor.callPrimary { session ->
            createAndPersistShopifyOrder(
                session = session,
                orderId = orderId,
                fulfillments = listOf(),
            )
        }

        setupOrderMatchWithPosOrder(brandOrder.token!!.toToken<BRAND_ORDER>(), dbPosOrder.id)

        val result = fulfillmentUpdateService.updateFulfillments(dbPosOrder.id)

        assertThat(result).isInstanceOf(FaireBrandOrderFulfillmentPushService.UpdateFulfillmentsResult.Skip::class.java)
        assertThat((result as FaireBrandOrderFulfillmentPushService.UpdateFulfillmentsResult.Skip).message)
            .isEqualTo("No fulfillments found for pos order")
    }

    @Test
    fun `service filters out fulfillments without tracking numbers`() {
        val brandOrder = createTestProductAndBrandOrder()
        val orderId = 6009L

        val dbPosOrder = transactor.callPrimary { session ->
            createAndPersistShopifyOrder(
                session = session,
                orderId = orderId,
                fulfillments = listOf(
                    ShopifyFulfillment(
                        id = 4010L,
                        trackingCompany = "USPS",
                        trackingNumber = "VALID123",
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                    ),
                    ShopifyFulfillment(
                        id = 4011L,
                        trackingCompany = "FedEx",
                        trackingNumber = null,
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                    ),
                    ShopifyFulfillment(
                        id = 4012L,
                        trackingCompany = "UPS",
                        trackingNumber = "",
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                    ),
                ),
            )
        }

        setupOrderMatchWithPosOrder(brandOrder.token!!.toToken<BRAND_ORDER>(), dbPosOrder.id)

        val result = fulfillmentUpdateService.updateFulfillments(dbPosOrder.id)

        assertThat(result).isInstanceOf(FaireBrandOrderFulfillmentPushService.UpdateFulfillmentsResult.Success::class.java)

        val updatedBrandOrder = brandFaireInternalClient.getBrandOrder(brandOrder.token!!.toToken<BRAND_ORDER>()).brandOrder!!
        assertThat(updatedBrandOrder.shipments).hasSize(1)
        assertThat(updatedBrandOrder.shipments[0].trackingCode).isEqualTo("VALID123")
    }

    @Test
    fun `service returns skip when all fulfillments have invalid tracking numbers`() {
        val brandOrder = createTestProductAndBrandOrder()
        val orderId = 6010L

        val dbPosOrder = transactor.callPrimary { session ->
            createAndPersistShopifyOrder(
                session = session,
                orderId = orderId,
                fulfillments = listOf(
                    ShopifyFulfillment(
                        id = 4013L,
                        trackingCompany = "USPS",
                        trackingNumber = null,
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                    ),
                    ShopifyFulfillment(
                        id = 4014L,
                        trackingCompany = "FedEx",
                        trackingNumber = "",
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                    ),
                ),
            )
        }

        setupOrderMatchWithPosOrder(brandOrder.token!!.toToken<BRAND_ORDER>(), dbPosOrder.id)

        val result = fulfillmentUpdateService.updateFulfillments(dbPosOrder.id)

        assertThat(result).isInstanceOf(FaireBrandOrderFulfillmentPushService.UpdateFulfillmentsResult.Skip::class.java)
        assertThat((result as FaireBrandOrderFulfillmentPushService.UpdateFulfillmentsResult.Skip).message)
            .isEqualTo("No fulfillments with valid tracking number or company found")
    }

    @Test
    fun `service calls API with empty shipments when all fulfillments are cancelled`() {
        val brandOrder = createTestProductAndBrandOrder()
        val orderId = 6012L

        val dbPosOrder = transactor.callPrimary { session ->
            createAndPersistShopifyOrder(
                session = session,
                orderId = orderId,
                fulfillments = listOf(
                    ShopifyFulfillment(
                        id = 4016L,
                        trackingCompany = "USPS",
                        trackingNumber = "TRACK999",
                        status = ShopifyFulfillmentStatus.CANCELLED.value,
                    ),
                    ShopifyFulfillment(
                        id = 4017L,
                        trackingCompany = "FedEx",
                        trackingNumber = "FEDEX999",
                        status = ShopifyFulfillmentStatus.CANCELLED.value,
                    ),
                ),
            )
        }

        setupOrderMatchWithPosOrder(brandOrder.token!!.toToken<BRAND_ORDER>(), dbPosOrder.id)

        val result = fulfillmentUpdateService.updateFulfillments(dbPosOrder.id)

        assertThat(result).isInstanceOf(FaireBrandOrderFulfillmentPushService.UpdateFulfillmentsResult.Success::class.java)
        val calls = brandFaireInternalClient.getUpdateShipmentsFromShopifyFulfillmentsCalls()
        assertThat(calls).hasSize(1)
        assertThat(calls.single().second).isEmpty()
    }

    @Test
    fun `single fulfillment with multiple tracking numbers pushes one InternalShipment per number`() {
        val brandOrder = createTestProductAndBrandOrder()
        val orderId = 6020L

        val dbPosOrder = transactor.callPrimary { session ->
            createAndPersistShopifyOrder(
                session = session,
                orderId = orderId,
                fulfillments = listOf(
                    ShopifyFulfillment(
                        id = 4020L,
                        trackingCompany = "USPS",
                        trackingNumber = "TN1",
                        trackingNumbers = listOf("TN1", "TN2", "TN3"),
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                    ),
                ),
            )
        }

        setupOrderMatchWithPosOrder(brandOrder.token!!.toToken<BRAND_ORDER>(), dbPosOrder.id)

        val result = fulfillmentUpdateService.updateFulfillments(dbPosOrder.id)

        assertThat(result).isInstanceOf(FaireBrandOrderFulfillmentPushService.UpdateFulfillmentsResult.Success::class.java)

        val updatedBrandOrder = brandFaireInternalClient.getBrandOrder(brandOrder.token!!.toToken<BRAND_ORDER>()).brandOrder!!
        assertThat(updatedBrandOrder.shipments).hasSize(3)
        assertThat(updatedBrandOrder.shipments.map { it.trackingCode }).containsExactlyInAnyOrder("TN1", "TN2", "TN3")
        updatedBrandOrder.shipments.forEach { shipment ->
            assertThat(shipment.provider).isEqualTo(ShipmentCarrier.USPS.name)
        }
    }

    @Test
    fun `fulfillment with trackingNumbers uses list and ignores single trackingNumber for count`() {
        val brandOrder = createTestProductAndBrandOrder()
        val orderId = 6021L

        val dbPosOrder = transactor.callPrimary { session ->
            createAndPersistShopifyOrder(
                session = session,
                orderId = orderId,
                fulfillments = listOf(
                    ShopifyFulfillment(
                        id = 4021L,
                        trackingCompany = "FedEx",
                        trackingNumber = "only",
                        trackingNumbers = listOf("A", "B"),
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                    ),
                ),
            )
        }

        setupOrderMatchWithPosOrder(brandOrder.token!!.toToken<BRAND_ORDER>(), dbPosOrder.id)

        val result = fulfillmentUpdateService.updateFulfillments(dbPosOrder.id)

        assertThat(result).isInstanceOf(FaireBrandOrderFulfillmentPushService.UpdateFulfillmentsResult.Success::class.java)

        val updatedBrandOrder = brandFaireInternalClient.getBrandOrder(brandOrder.token!!.toToken<BRAND_ORDER>()).brandOrder!!
        assertThat(updatedBrandOrder.shipments).hasSize(2)
        assertThat(updatedBrandOrder.shipments.map { it.trackingCode }).containsExactlyInAnyOrder("A", "B")
    }

    @Test
    fun `multiple fulfillments where one has trackingNumbers and one has only trackingNumber`() {
        val brandOrder = createTestProductAndBrandOrder()
        val orderId = 6022L

        val dbPosOrder = transactor.callPrimary { session ->
            createAndPersistShopifyOrder(
                session = session,
                orderId = orderId,
                fulfillments = listOf(
                    ShopifyFulfillment(
                        id = 4022L,
                        trackingCompany = "USPS",
                        trackingNumber = "X",
                        trackingNumbers = listOf("X", "Y"),
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                    ),
                    ShopifyFulfillment(
                        id = 4023L,
                        trackingCompany = "DHL Express",
                        trackingNumber = "Z",
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                    ),
                ),
            )
        }

        setupOrderMatchWithPosOrder(brandOrder.token!!.toToken<BRAND_ORDER>(), dbPosOrder.id)

        val result = fulfillmentUpdateService.updateFulfillments(dbPosOrder.id)

        assertThat(result).isInstanceOf(FaireBrandOrderFulfillmentPushService.UpdateFulfillmentsResult.Success::class.java)

        val updatedBrandOrder = brandFaireInternalClient.getBrandOrder(brandOrder.token!!.toToken<BRAND_ORDER>()).brandOrder!!
        assertThat(updatedBrandOrder.shipments).hasSize(3)
        assertThat(updatedBrandOrder.shipments.map { it.trackingCode }).containsExactlyInAnyOrder("X", "Y", "Z")
    }

    @Test
    fun `service deduplication keeps carrier from most recently updated fulfillment`() {
        val brandOrder = createTestProductAndBrandOrder()
        val orderId = 6031L

        val dbPosOrder = transactor.callPrimary { session ->
            createAndPersistShopifyOrder(
                session = session,
                orderId = orderId,
                fulfillments = listOf(
                    ShopifyFulfillment(
                        id = 4032L,
                        trackingCompany = "USPS",
                        trackingNumber = "DUP456",
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                        updatedAt = "2024-01-01T00:00:00Z", // older
                    ),
                    ShopifyFulfillment(
                        id = 4033L,
                        trackingCompany = "FedEx",
                        trackingNumber = "DUP456",
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                        updatedAt = "2024-06-01T00:00:00Z", // newer — its carrier should win
                    ),
                ),
            )
        }

        setupOrderMatchWithPosOrder(brandOrder.token!!.toToken<BRAND_ORDER>(), dbPosOrder.id)

        val result = fulfillmentUpdateService.updateFulfillments(dbPosOrder.id)

        assertThat(result).isInstanceOf(FaireBrandOrderFulfillmentPushService.UpdateFulfillmentsResult.Success::class.java)

        val calls = brandFaireInternalClient.getUpdateShipmentsFromShopifyFulfillmentsCalls()
        assertThat(calls).hasSize(1)
        val shipments = calls.single().second
        assertThat(shipments).hasSize(1)
        assertThat(shipments.single().trackingCode).isEqualTo("DUP456")
        // The FedEx fulfillment has the later updatedAt, so its carrier should be kept
        assertThat(shipments.single().provider).isEqualTo(ShipmentCarrier.FEDEX.name)
    }

    @Test
    @Requirement("SCS-16-4")
    @WithLogLevel(LogLevel.WARN)
    fun `service handles API failures gracefully`() {
        val brandOrder = createTestProductAndBrandOrder()
        val orderId = 6011L

        val dbPosOrder = transactor.callPrimary { session ->
            createAndPersistShopifyOrder(
                session = session,
                orderId = orderId,
                fulfillments = listOf(
                    ShopifyFulfillment(
                        id = 4015L,
                        trackingCompany = "USPS",
                        trackingNumber = "TRACK123",
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                    ),
                ),
            )
        }

        setupOrderMatchWithPosOrder(brandOrder.token!!.toToken<BRAND_ORDER>(), dbPosOrder.id)

        // Set up API failure
        brandFaireInternalClient.updateShipmentsFromShopifyFulfillmentsApiFailureException = ApiFailureException(
            ApiFailure(
                requestMethod = "POST",
                requestUrl = "/internal/brand-orders/{brand_order_token}/shipments/update-from-shopify-fulfillments",
                message = "Requested API failure",
                reason = ApiFailureReason.NETWORK_ERROR,
            ),
        )

        val result = fulfillmentUpdateService.updateFulfillments(dbPosOrder.id)

        assertThat(result).isInstanceOf(FaireBrandOrderFulfillmentPushService.UpdateFulfillmentsResult.Error::class.java)
        assertThat(TestWarningAppender.takeLastMessagesContaining("Failed to update shipments from Shopify fulfillments"))
            .isNotEmpty()
        val errorResult = result as FaireBrandOrderFulfillmentPushService.UpdateFulfillmentsResult.Error
        assertThat(errorResult.brandOrderToken).isEqualTo(brandOrder.token!!.toToken<BRAND_ORDER>())
    }

    @Test
    fun `persists SUCCEEDED sync status after successful fulfillment push`() {
        val brandOrder = createTestProductAndBrandOrder()
        val orderId = 7001L

        val dbPosOrder = transactor.callPrimary { session ->
            createAndPersistShopifyOrder(
                session = session,
                orderId = orderId,
                fulfillments = listOf(
                    ShopifyFulfillment(
                        id = 5001L,
                        trackingCompany = "USPS",
                        trackingNumber = "9999999990",
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                    ),
                ),
            )
        }

        setupOrderMatchWithPosOrder(brandOrder.token!!.toToken<BRAND_ORDER>(), dbPosOrder.id)

        val result = fulfillmentUpdateService.updateFulfillments(dbPosOrder.id)

        assertThat(result).isInstanceOf(FaireBrandOrderFulfillmentPushService.UpdateFulfillmentsResult.Success::class.java)

        val orderMatchId = transactor.callPrimaryReadOnly { session ->
            FaireBrandOrderMatchQueries.singleOrNullByPosOrder(session, session.load(dbPosOrder.id))!!.id
        }
        transactor.callPrimaryReadOnly { session ->
            val syncStatus = BrandOrderFulfillmentSyncStatusQueries.singleOrNullByBrandOrderMatchId(session, orderMatchId)
            assertThat(syncStatus).isNotNull()
            assertThat(syncStatus!!.fulfillmentSyncStatus).isEqualTo(FulfillmentSyncStatus.SUCCEEDED)
            assertThat(syncStatus.fulfillmentSyncSkipReason).isNull()
            assertThat(syncStatus.updatedAt).isNotNull()
        }
    }

    @Test
    fun `persists SKIPPED sync status with skip reason after skipped fulfillment push`() {
        val brandOrder = createTestProductAndBrandOrder()
        val orderId = 7002L

        val dbPosOrder = transactor.callPrimary { session ->
            createAndPersistShopifyOrder(
                session = session,
                orderId = orderId,
                fulfillments = listOf(
                    ShopifyFulfillment(
                        id = 5002L,
                        trackingCompany = "USPS",
                        trackingNumber = "9999999991",
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                    ),
                ),
            )
        }

        setupOrderMatchWithPosOrder(brandOrder.token!!.toToken<BRAND_ORDER>(), dbPosOrder.id)

        brandFaireInternalClient.updateShipmentsFromShopifyFulfillmentsResponse =
            InternalUpdateShipmentsFromShopifyFulfillmentsResponse(
                skipped = true,
                skipReason = ShopifyFulfillmentSyncSkipReason.FAIRE_FUNDED_FREE_SHIPPING,
            )

        val result = fulfillmentUpdateService.updateFulfillments(dbPosOrder.id)

        assertThat(result).isInstanceOf(FaireBrandOrderFulfillmentPushService.UpdateFulfillmentsResult.Success::class.java)

        val orderMatchId = transactor.callPrimaryReadOnly { session ->
            FaireBrandOrderMatchQueries.singleOrNullByPosOrder(session, session.load(dbPosOrder.id))!!.id
        }
        transactor.callPrimaryReadOnly { session ->
            val syncStatus = BrandOrderFulfillmentSyncStatusQueries.singleOrNullByBrandOrderMatchId(session, orderMatchId)
            assertThat(syncStatus).isNotNull()
            assertThat(syncStatus!!.fulfillmentSyncStatus).isEqualTo(FulfillmentSyncStatus.SKIPPED)
            assertThat(syncStatus.fulfillmentSyncSkipReason)
                .isEqualTo(ShopifyFulfillmentSyncSkipReason.FAIRE_FUNDED_FREE_SHIPPING)
        }
    }

    @Test
    @Requirement("SCS-16-4")
    fun `persists ERRORED sync status after API failure`() {
        val brandOrder = createTestProductAndBrandOrder()
        val orderId = 7003L

        val dbPosOrder = transactor.callPrimary { session ->
            createAndPersistShopifyOrder(
                session = session,
                orderId = orderId,
                fulfillments = listOf(
                    ShopifyFulfillment(
                        id = 5003L,
                        trackingCompany = "USPS",
                        trackingNumber = "9999999992",
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                    ),
                ),
            )
        }

        setupOrderMatchWithPosOrder(brandOrder.token!!.toToken<BRAND_ORDER>(), dbPosOrder.id)

        brandFaireInternalClient.updateShipmentsFromShopifyFulfillmentsApiFailureException = ApiFailureException(
            ApiFailure(
                requestMethod = "POST",
                message = "Simulated API failure",
                reason = ApiFailureReason.INTERNAL_SERVER_ERROR,
            ),
        )

        val result = fulfillmentUpdateService.updateFulfillments(dbPosOrder.id)

        assertThat(result).isInstanceOf(FaireBrandOrderFulfillmentPushService.UpdateFulfillmentsResult.Error::class.java)

        val orderMatchId = transactor.callPrimaryReadOnly { session ->
            FaireBrandOrderMatchQueries.singleOrNullByPosOrder(session, session.load(dbPosOrder.id))!!.id
        }
        transactor.callPrimaryReadOnly { session ->
            val syncStatus = BrandOrderFulfillmentSyncStatusQueries.singleOrNullByBrandOrderMatchId(session, orderMatchId)
            assertThat(syncStatus).isNotNull()
            assertThat(syncStatus!!.fulfillmentSyncStatus).isEqualTo(FulfillmentSyncStatus.ERRORED)
            assertThat(syncStatus.fulfillmentSyncSkipReason).isNull()
        }
    }

    @Test
    @Requirement("SCS-15-1", "SCS-16-4")
    fun `a push error keeps the cost hold and only its cost needed tag`() {
        val posOrderId = createShippingCostFixture()
        val matchId = orderMatchIdFor(posOrderId)
        brandFaireInternalClient.updateShipmentsFromShopifyFulfillmentsResponse =
            InternalUpdateShipmentsFromShopifyFulfillmentsResponse(
                skipped = true,
                skipReason = ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED,
            )
        fulfillmentUpdateService.updateFulfillments(posOrderId)
        brandFaireInternalClient.updateShipmentsFromShopifyFulfillmentsApiFailureException =
            ApiFailureException(ApiFailure(reason = ApiFailureReason.NETWORK_ERROR))

        fulfillmentUpdateService.updateFulfillments(posOrderId)
        tagService.recalculateTag(matchId)

        transactor.callPrimaryReadOnly { session ->
            val syncStatus = BrandOrderFulfillmentSyncStatusQueries.singleOrNullByBrandOrderMatchId(session, matchId)!!
            with(syncStatus) {
                assertThat(fulfillmentSyncStatus).isEqualTo(FulfillmentSyncStatus.ERRORED)
                assertThat(fulfillmentSyncSkipReason).isEqualTo(ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED)
            }
        }
        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(shippingCostMerchantId(), SHIPPING_COST_ORDER_ID))
            .contains(BrandOrderFulfillmentSyncTagService.SHIPPING_COST_NEEDED_TAG)
            .doesNotContain(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)
        brandsPosTester.inBrandLinkScope {
            assertThat(statusService.getStatus(SHIPPING_COST_ORDER_ID.toString()).status)
                .isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_SHIPPING_COST_NEEDED)
        }
    }

    @Test
    @Requirement("SCS-1-2")
    fun `disabled rollout does not opt into cost resolution`() {
        val posOrderId = createShippingCostFixture()
        settingsMutator.writeSingleValue(ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014, false)
        fulfillmentUpdateService.updateFulfillments(posOrderId)
        with(brandFaireInternalClient.lastShippingCostSyncRequest!!) {
            assertThat(resolveShippingCost).isFalse()
        }
    }

    @Test
    @Requirement("SCS-35-2", "SCS-35-2-S1", "SCS-35-2-S2")
    fun `counts only real cost hold transitions with rollout enabled`() {
        exerciseRepeatedCostHoldTransitions(enabled = true)

        assertThatMetric(ShippingCostNeededEnteredMetric).hasCountOf(1)
        assertThatMetric(ShippingCostNeededLeftMetric)
            .withLabels(ShippingCostNeededLeftMetric.Labels.HOW withValue ShippingCostNeededLeftMetric.How.PAYMENT_INITIATED)
            .hasCountOf(1)
    }

    @Test
    @Requirement("SCS-35-2")
    fun `cost hold transitions record no metrics with rollout disabled`() {
        exerciseRepeatedCostHoldTransitions(enabled = false)

        assertThatMetric(ShippingCostNeededEnteredMetric).recordedNoMetrics()
        assertThatMetric(ShippingCostNeededLeftMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    @Requirement("SCS-35-2", "SCS-35-2-S2")
    fun `successful sync classifies a hold resolved on Faire`() {
        val posOrderId = createShippingCostFixture()
        brandFaireInternalClient.updateShipmentsFromShopifyFulfillmentsResponse =
            InternalUpdateShipmentsFromShopifyFulfillmentsResponse(
                skipped = true,
                skipReason = ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED,
            )
        fulfillmentUpdateService.updateFulfillments(posOrderId)
        brandFaireInternalClient.updateShipmentsFromShopifyFulfillmentsResponse =
            InternalUpdateShipmentsFromShopifyFulfillmentsResponse()

        fulfillmentUpdateService.updateFulfillments(posOrderId)

        assertThatMetric(ShippingCostNeededLeftMetric)
            .withLabels(ShippingCostNeededLeftMetric.Labels.HOW withValue ShippingCostNeededLeftMetric.How.RESOLVED_ON_FAIRE)
            .hasCountOf(1)
    }

    private fun exerciseRepeatedCostHoldTransitions(enabled: Boolean) {
        val posOrderId = createShippingCostFixture()
        settingsMutator.writeSingleValue(ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014, enabled)
        brandFaireInternalClient.updateShipmentsFromShopifyFulfillmentsResponse =
            InternalUpdateShipmentsFromShopifyFulfillmentsResponse(
                skipped = true,
                skipReason = ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED,
            )
        fulfillmentUpdateService.updateFulfillments(posOrderId)
        fulfillmentUpdateService.updateFulfillments(posOrderId)
        brandFaireInternalClient.updateShipmentsFromShopifyFulfillmentsResponse =
            InternalUpdateShipmentsFromShopifyFulfillmentsResponse(
                skipped = true,
                skipReason = ShopifyFulfillmentSyncSkipReason.PAYMENT_INITIATED,
            )
        fulfillmentUpdateService.updateFulfillments(posOrderId)
        fulfillmentUpdateService.updateFulfillments(posOrderId)
    }

    @Test
    fun `successful sync forwards the rollout gate`() {
        val posOrderId = createShippingCostFixture()
        fulfillmentUpdateService.updateFulfillments(posOrderId)
        assertThat(brandFaireInternalClient.lastShippingCostSyncRequest!!.resolveShippingCost).isTrue()
    }

    @Test
    @Requirement("SCS-10-1", "SCS-15-1")
    fun `cost needed sync does not require a held order read`() {
        val posOrderId = createShippingCostFixture()
        val matchId = orderMatchIdFor(posOrderId)
        brandFaireInternalClient.updateShipmentsFromShopifyFulfillmentsResponse =
            InternalUpdateShipmentsFromShopifyFulfillmentsResponse(
                skipped = true,
                skipReason = ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED,
            )
        brandFaireInternalClient.getBrandOrderApiFailureException = ApiFailureException(
            ApiFailure(
                requestMethod = "GET",
                message = "Orders unavailable",
                reason = ApiFailureReason.INTERNAL_SERVER_ERROR,
            ),
        )

        val result = fulfillmentUpdateService.updateFulfillments(posOrderId)

        assertThat(result).isInstanceOf(FaireBrandOrderFulfillmentPushService.UpdateFulfillmentsResult.Success::class.java)
        transactor.callPrimaryReadOnly { session ->
            val dbStatus = BrandOrderFulfillmentSyncStatusQueries.singleOrNullByBrandOrderMatchId(session, matchId)!!
            with(dbStatus) {
                assertThat(fulfillmentSyncStatus).isEqualTo(FulfillmentSyncStatus.SKIPPED)
                assertThat(fulfillmentSyncSkipReason).isEqualTo(ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED)
            }
        }
        tagService.recalculateTag(matchId)
        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(shippingCostMerchantId(), SHIPPING_COST_ORDER_ID))
            .contains(BrandOrderFulfillmentSyncTagService.SHIPPING_COST_NEEDED_TAG)
            .doesNotContain(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)
    }

    @Test
    @Requirement("SCS-10-1", "SCS-15-1")
    fun `punctuation variants are sent to Orders only once`() {
        settingsMutator.writeSingleValue(ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014, true)
        val posOrderId = createShippingCostFixture(trackingNumbers = listOf("1Z-999", "1Z999", "NEW1"))
        val matchId = orderMatchIdFor(posOrderId)
        brandFaireInternalClient.updateShipmentsFromShopifyFulfillmentsResponse =
            InternalUpdateShipmentsFromShopifyFulfillmentsResponse(
                skipped = true,
                skipReason = ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED,
            )

        fulfillmentUpdateService.updateFulfillments(posOrderId)

        assertThat(brandFaireInternalClient.lastShippingCostSyncRequest!!.shipments.map { it.trackingCode })
            .containsExactly("1Z-999", "NEW1")
        transactor.callPrimaryReadOnly { session ->
            val dbStatus = BrandOrderFulfillmentSyncStatusQueries.singleOrNullByBrandOrderMatchId(session, matchId)!!
            with(dbStatus) {
                assertThat(fulfillmentSyncStatus).isEqualTo(FulfillmentSyncStatus.SKIPPED)
                assertThat(fulfillmentSyncSkipReason).isEqualTo(ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED)
            }
        }
        tagService.recalculateTag(matchId)
        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(shippingCostMerchantId(), SHIPPING_COST_ORDER_ID))
            .contains(BrandOrderFulfillmentSyncTagService.SHIPPING_COST_NEEDED_TAG)
            .doesNotContain(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)
    }

    @Test
    @Requirement("SCS-10-1", "SCS-15-1")
    fun `missing cost replaces the failed tag with Shipping Cost Needed`() {
        val posOrderId = createShippingCostFixture()
        val matchId = orderMatchIdFor(posOrderId)
        brandFaireInternalClient.updateShipmentsFromShopifyFulfillmentsResponse =
            InternalUpdateShipmentsFromShopifyFulfillmentsResponse(
                skipped = true,
                skipReason = ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED,
            )
        fulfillmentUpdateService.updateFulfillments(posOrderId)
        tagService.recalculateTag(matchId)
        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(shippingCostMerchantId(), SHIPPING_COST_ORDER_ID))
            .contains(BrandOrderFulfillmentSyncTagService.SHIPPING_COST_NEEDED_TAG)
            .doesNotContain(BrandOrderFulfillmentSyncTagService.FULFILLMENT_SYNC_FAILED_TAG)
    }

    @Test
    @Requirement("SCS-16-4")
    fun `3PB response does not add a cost needed tag`() {
        val posOrderId = createShippingCostFixture()
        val matchId = orderMatchIdFor(posOrderId)
        brandFaireInternalClient.updateShipmentsFromShopifyFulfillmentsResponse =
            InternalUpdateShipmentsFromShopifyFulfillmentsResponse(skipped = false)
        fulfillmentUpdateService.updateFulfillments(posOrderId)
        tagService.recalculateTag(matchId)
        assertThat(shopifyOrderTagsGraphQLClient.getTagsForOrder(shippingCostMerchantId(), SHIPPING_COST_ORDER_ID))
            .doesNotContain(BrandOrderFulfillmentSyncTagService.SHIPPING_COST_NEEDED_TAG)
    }

    companion object {
        @BeforeAll
        @JvmStatic
        fun registerWarningAppender() {
            Logger.addExternalLoggerFactory(TestWarningAppender.getFactory())
        }
    }

    private fun createShippingCostFixture(trackingNumbers: List<String> = listOf(SHIPPING_COST_TRACKING_CODE)): Id<DbPosOrder> {
        val brandOrder = createTestProductAndBrandOrder()
        val dbPosOrder = transactor.callPrimary { session ->
            createAndPersistShopifyOrder(
                session = session,
                orderId = SHIPPING_COST_ORDER_ID,
                fulfillments = listOf(
                    ShopifyFulfillment(
                        id = SHIPPING_COST_ORDER_ID,
                        trackingCompany = "USPS",
                        trackingNumber = SHIPPING_COST_TRACKING_CODE,
                        trackingNumbers = trackingNumbers,
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                    ),
                ),
            )
        }
        setupOrderMatchWithPosOrder(brandOrder.token!!.toToken(), dbPosOrder.id)
        return dbPosOrder.id
    }

    private fun orderMatchIdFor(posOrderId: Id<DbPosOrder>): Id<DbFaireBrandOrderMatch> = transactor.callPrimaryReadOnly { session ->
        FaireBrandOrderMatchQueries.singleOrNullByPosOrder(session, session.load(posOrderId))!!.id
    }

    private fun shippingCostMerchantId(): String = transactor.callPrimaryReadOnly { session ->
        session.load<DbPosLink>(brandsPosTester.posLinkId!!).credentialsOrNull()!!.merchantId
    }

    private fun createTestProductAndBrandOrder(
        brandPriceCents: Long = 1000,
    ): InternalBrandOrder {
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
                        brandPriceCents = brandPriceCents,
                    ),
                ),
            ),
        )
    }

    private fun createAndPersistShopifyOrder(
        session: WriteSession,
        orderId: Long,
        fulfillments: List<ShopifyFulfillment>,
    ): DbPosOrder {
        val order = shopifyClient.addOrder(
            ShopifyOrder(
                id = orderId,
                fulfillments = fulfillments,
            ),
        )

        val dbPosLink = session.load<DbPosLink>(brandsPosTester.posLinkId!!)
        return shopifyDbPosOrderPersistor.createShopifyOrder(session, dbPosLink.id, order)
    }

    private fun setupOrderMatchWithPosOrder(
        brandOrderToken: Token<BRAND_ORDER>,
        dbPosOrderId: Id<DbPosOrder>,
    ) {
        // Persist brand order to database and create order matches
        brandsPosTester.runFaireBrandPullTasks()

        // Advance order match to CREATE_SUCCEEDED state so we can link the pos order
        brandOrderMatchAdvancer.advanceOrderMatchTo(
            finalSyncState = CREATE_SUCCEEDED,
            orderToken = brandOrderToken.id,
            posLinkId = brandsPosTester.posLinkId!!,
        )

        // Link the pos order to the order match
        transactor.callPrimary { session ->
            linkPosOrderToOrderMatch(
                session = session,
                brandOrderToken = brandOrderToken,
                dbPosOrderId = dbPosOrderId,
            )
        }
    }

    private fun linkPosOrderToOrderMatch(
        session: WriteSession,
        brandOrderToken: Token<BRAND_ORDER>,
        dbPosOrderId: Id<DbPosOrder>,
    ) {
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

        // Link pos order if not already linked and no draft order exists
        if (orderMatch.posDraftOrder == null &&
            (orderMatch.pos_order == null || orderMatch.pos_order!!.id != dbPosOrder.id)
        ) {
            require(orderMatch.sync_state == CREATE_SUCCEEDED) {
                "Order match must be in CREATE_SUCCEEDED state to link pos order, but was in ${orderMatch.sync_state}"
            }
            orderMatch.syncStateManager.posOrderCreatePersisted(dbPosOrder)
        }
    }
}
