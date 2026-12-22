package com.faire.shop_integration.converters

import com.faire.common.SecureRandomString
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.shopify.CreateShopifyFulfillmentRequest
import com.faire.proto.shopify.CreateShopifyFulfillmentRequest.Fulfillment.LineItemsByFulfillmentOrder
import com.faire.proto.shopify.CreateShopifyFulfillmentRequest.Fulfillment.TrackingInfo
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.retailers.internal_service.InternalShipment
import com.faire.shop_integration.faire.brand.DbFaireBrandShipmentTable
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.callPrimaryReadOnlyWithoutIndexChecking
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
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
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)
internal class FaireToShopifyFulfillmentsConverterTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        clock.advance(2, TimeUnit.HOURS)
        createAndPersistDbShipments()
    }

    @Test
    fun `convert 1 Faire shipment to 1 Shopify fulfillment`() {
        val fulfillmentRequests = FaireToShopifyFulfillmentsConverter.convertShipmentsToFulfillmentRequests(
            shipmentsAsTrackingInfo = getShipmentsAsTrackingInfo(1),
            fulfillmentOrderIds = listOf(1L),
        )

        val expectedFulfillmentRequest = CreateShopifyFulfillmentRequest.Fulfillment(
            lineItemsByFulfillmentOrder = listOf(LineItemsByFulfillmentOrder(1L)),
            trackingInfo = TrackingInfo(
                number = "tracking_code_1",
                company = "provider_1",
            ),
        )

        assertThat(fulfillmentRequests.single()).isEqualTo(expectedFulfillmentRequest)
    }

    @Test
    fun `convert 1 Faire shipment to 3 Shopify fulfillments`() {
        val fulfillmentRequests = FaireToShopifyFulfillmentsConverter.convertShipmentsToFulfillmentRequests(
            shipmentsAsTrackingInfo = getShipmentsAsTrackingInfo(1),
            fulfillmentOrderIds = listOf(1L, 2L, 3L),
        )

        val expectedFulfillmentRequest1 = CreateShopifyFulfillmentRequest.Fulfillment(
            lineItemsByFulfillmentOrder = listOf(LineItemsByFulfillmentOrder(1L)),
            trackingInfo = TrackingInfo(
                number = "tracking_code_1",
                company = "provider_1",
            ),
        )
        val expectedFulfillmentRequest2 = CreateShopifyFulfillmentRequest.Fulfillment(
            lineItemsByFulfillmentOrder = listOf(LineItemsByFulfillmentOrder(2L)),
            trackingInfo = TrackingInfo(
                number = null,
                company = null,
            ),
        )
        val expectedFulfillmentRequest3 = CreateShopifyFulfillmentRequest.Fulfillment(
            lineItemsByFulfillmentOrder = listOf(LineItemsByFulfillmentOrder(3L)),
            trackingInfo = TrackingInfo(
                number = null,
                company = null,
            ),
        )

        assertThat(fulfillmentRequests).containsExactlyInAnyOrder(
            expectedFulfillmentRequest1,
            expectedFulfillmentRequest2,
            expectedFulfillmentRequest3,
        )
    }

    @Test
    fun `convert 3 Faire shipments to 2 Shopify fulfillments`() {
        val fulfillmentRequests = FaireToShopifyFulfillmentsConverter.convertShipmentsToFulfillmentRequests(
            shipmentsAsTrackingInfo = getShipmentsAsTrackingInfo(3),
            fulfillmentOrderIds = listOf(1L, 2L),
        )

        val expectedFulfillmentRequest1 = CreateShopifyFulfillmentRequest.Fulfillment(
            lineItemsByFulfillmentOrder = listOf(LineItemsByFulfillmentOrder(1L)),
            trackingInfo = TrackingInfo(
                number = "tracking_code_1",
                company = "provider_1",
            ),
        )
        val expectedFulfillmentRequest2 = CreateShopifyFulfillmentRequest.Fulfillment(
            lineItemsByFulfillmentOrder = listOf(LineItemsByFulfillmentOrder(2L)),
            trackingInfo = TrackingInfo(
                number = "tracking_code_2",
                company = "provider_2",
            ),
        )

        assertThat(fulfillmentRequests).containsExactlyInAnyOrder(
            expectedFulfillmentRequest1,
            expectedFulfillmentRequest2,
        )
    }

    @Test
    fun `convert 0 Faire shipment to 2 Shopify fulfillments`() {
        val fulfillmentRequests = FaireToShopifyFulfillmentsConverter.convertShipmentsToFulfillmentRequests(
            shipmentsAsTrackingInfo = getShipmentsAsTrackingInfo(0),
            fulfillmentOrderIds = listOf(1L, 2L),
        )

        val expectedFulfillmentRequest1 = CreateShopifyFulfillmentRequest.Fulfillment(
            lineItemsByFulfillmentOrder = listOf(LineItemsByFulfillmentOrder(1L)),
            trackingInfo = TrackingInfo(
                number = null,
                company = null,
            ),
        )
        val expectedFulfillmentRequest2 = CreateShopifyFulfillmentRequest.Fulfillment(
            lineItemsByFulfillmentOrder = listOf(LineItemsByFulfillmentOrder(2L)),
            trackingInfo = TrackingInfo(
                number = null,
                company = null,
            ),
        )

        assertThat(fulfillmentRequests).containsExactlyInAnyOrder(
            expectedFulfillmentRequest1,
            expectedFulfillmentRequest2,
        )
    }

    @Test
    fun `convert 3 Faire shipments to 3 Shopify fulfillments`() {
        val fulfillmentRequests = FaireToShopifyFulfillmentsConverter.convertShipmentsToFulfillmentRequests(
            shipmentsAsTrackingInfo = getShipmentsAsTrackingInfo(3),
            fulfillmentOrderIds = listOf(1L, 2L, 3L),
        )

        val expectedFulfillmentRequest1 = CreateShopifyFulfillmentRequest.Fulfillment(
            lineItemsByFulfillmentOrder = listOf(LineItemsByFulfillmentOrder(1L)),
            trackingInfo = TrackingInfo(
                number = "tracking_code_1",
                company = "provider_1",
            ),
        )
        val expectedFulfillmentRequest2 = CreateShopifyFulfillmentRequest.Fulfillment(
            lineItemsByFulfillmentOrder = listOf(LineItemsByFulfillmentOrder(2L)),
            trackingInfo = TrackingInfo(
                number = "tracking_code_2",
                company = "provider_2",
            ),
        )
        val expectedFulfillmentRequest3 = CreateShopifyFulfillmentRequest.Fulfillment(
            lineItemsByFulfillmentOrder = listOf(LineItemsByFulfillmentOrder(3L)),
            trackingInfo = TrackingInfo(
                number = "tracking_code_3",
                company = "provider_3",
            ),
        )

        assertThat(fulfillmentRequests).containsExactlyInAnyOrder(
            expectedFulfillmentRequest1,
            expectedFulfillmentRequest2,
            expectedFulfillmentRequest3,
        )
    }

    private fun getShipmentsAsTrackingInfo(numberOfShipments: Int): List<TrackingInfo> {
        return transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            session.createYawnCriteria(DbFaireBrandShipmentTable).list().take(numberOfShipments)
        }.map { dbShipment ->
            TrackingInfo(
                number = dbShipment.trackingCode,
                company = dbShipment.provider,
            )
        }
    }

    private fun createAndPersistDbShipments() {
        val product = createFaireProduct()
        brandsPosTester.runFaireBrandPullTasks()
        clock.advance(2, TimeUnit.HOURS)

        brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = product.token,
                        productOptionToken = product.options[0].token,
                    ),
                ),
                shipments = (1..3).map { index ->
                    InternalShipment(
                        token = "s_shipment$index",
                        trackingCode = "tracking_code_$index",
                        provider = "provider_$index",
                    )
                },
            ),
        )

        brandsPosTester.runFaireBrandPullTasks()
    }

    private fun createFaireProduct(): Product {
        return productBuilderProvider.get()
            .setLifecycleState(UNPUBLISHED)
            .setUnitMultiplier(1L)
            .setImages(listOf())
            .addProductOption(
                productVariants = listOf(),
                brandCode = "ABC-123 ${SecureRandomString.random(6)}",
            ) { lifecycleState = UNPUBLISHED }
            .build(brandsPosTester.brandToken)
    }
}
