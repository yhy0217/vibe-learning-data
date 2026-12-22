package com.faire.shipping.fulfillment.service

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.orders.events.BrandOrderEvent
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.persistence.Transactor
import com.faire.proto.data.BrandOrder
import com.faire.session.TestWriteModeAdjudicatorModule
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipments.event_consumers.ShippingBrandOrderBatchReplicatedEntityEventConsumer
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequest
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequestItem
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentShipment
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.persistence.ShippingCrdbReplicationEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType
import com.faire.shipping.proto.FulfillmentRequest.FulfillmentStatus
import com.faire.shipping.proto.FulfillmentRequest.PushStatus
import com.faire.shipping.proto.FulfillmentShipmentStatus
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.Rule
import org.junit.Test
import java.time.Duration

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentInFlightQuantityReaderTest {
    @get:Rule
    val rule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            TestCrdbDefaultCustomModuleAddOn,
            FulfillmentEntitiesModule,
            ShippingOrdersEntitiesModule,
            ShippingCatalogsEntitiesModule,
            ShippingCrdbReplicationEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
            TestWriteModeAdjudicatorModule,
        )
        .build()

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var requestFactory: DbFulfillmentRequest.Factory

    @Inject
    private lateinit var itemFactory: DbFulfillmentRequestItem.Factory

    @Inject
    private lateinit var shipmentFactory: DbFulfillmentShipment.Factory

    @Inject
    private lateinit var brandOrderConsumer: ShippingBrandOrderBatchReplicatedEntityEventConsumer

    private val matchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()

    @Test
    fun `sums regular items of pushed requests that have no linked shipment`() {
        createRequest(matchToken to 3L, Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>() to 100L)
        createRequest(matchToken to 4L)
        createRequest(matchToken to 100L, pushStatus = PushStatus.NOT_PUSHED)
        createRequest(matchToken to 100L, pushStatus = PushStatus.CANCELED)
        createRequest(matchToken to 100L, itemType = FulfillmentRequestItemType.TESTER)
        val shippedRequestToken = createRequest(matchToken to 100L)
        transactor.callPrimary { session ->
            shipmentFactory.create(
                session = session,
                fulfillmentRequestToken = shippedRequestToken,
                shipmentToken = Token.generate<SHIPMENT>(),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                fulfillmentShipmentStatus = FulfillmentShipmentStatus.AWAITING_PICKING,
            )
        }

        assertThat(read(matchToken)).isEqualTo(mapOf(matchToken to FulfillmentInFlightCases(normalCases = 7L)))
    }

    @Test
    fun `counts requests whose only shipment rows are not linked to a shipment yet`() {
        val unlinkedRequestToken = createRequest(matchToken to 5L)
        transactor.callPrimary { session ->
            shipmentFactory.createUnlinked(
                session = session,
                fulfillmentRequestToken = unlinkedRequestToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                externalShipmentId = "unlinked-box",
                trackingCode = null,
                carrier = null,
            )
        }

        assertThat(read(matchToken)).isEqualTo(mapOf(matchToken to FulfillmentInFlightCases(normalCases = 5L)))
    }

    @Test
    fun `ignores brand orders that shipped, were delivered or were canceled`() {
        createRequest(matchToken to 1L, brandOrderState = BrandOrder.State.PROCESSING)
        createRequest(matchToken to 2L, brandOrderState = BrandOrder.State.BACKORDERED)
        createRequest(matchToken to 100L, brandOrderState = BrandOrder.State.SHIPPED)
        createRequest(matchToken to 100L, brandOrderState = BrandOrder.State.DELIVERED)
        createRequest(matchToken to 100L, brandOrderState = BrandOrder.State.CANCELED)

        assertThat(read(matchToken)).isEqualTo(mapOf(matchToken to FulfillmentInFlightCases(normalCases = 3L)))
    }

    @Test
    fun `ignores items created before the lookback window`() {
        createRequest(matchToken to 100L)
        clock.advance(Duration.ofDays(305))
        createRequest(matchToken to 2L)
        clock.advance(Duration.ofDays(61))
        createRequest(matchToken to 3L)

        assertThat(read(matchToken)).isEqualTo(mapOf(matchToken to FulfillmentInFlightCases(normalCases = 5L)))
    }

    @Test
    fun `counts unshipped items created just inside the lookback window`() {
        createRequest(matchToken to 6L)
        clock.advance(Duration.ofDays(364))

        assertThat(read(matchToken)).isEqualTo(mapOf(matchToken to FulfillmentInFlightCases(normalCases = 6L)))
    }

    @Test
    fun `counts an item at the lookback cutoff but not one second before it`() {
        createRequest(matchToken to 2L)
        clock.advance(Duration.ofSeconds(1))
        createRequest(matchToken to 6L)
        clock.advance(Duration.ofDays(365))

        assertThat(read(matchToken)).isEqualTo(mapOf(matchToken to FulfillmentInFlightCases(normalCases = 6L)))
    }

    @Test
    fun `returns nothing when every item is older than the lookback window`() {
        createRequest(matchToken to 6L)
        clock.advance(Duration.ofDays(366))

        assertThat(read(matchToken)).isEmpty()
    }

    @Test
    fun `reports requests in exception as exception cases`() {
        createRequest(matchToken to 100L, fulfillmentStatus = FulfillmentStatus.VENDOR_EXCEPTION)
        createRequest(matchToken to 2L)

        assertThat(read(matchToken)).isEqualTo(
            mapOf(matchToken to FulfillmentInFlightCases(normalCases = 2L, exceptionCases = 100L)),
        )
    }

    @Test
    fun `counts batched requests that have no brand order`() {
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        createRequest(
            matchToken to 4L,
            fulfillmentOrderToken = fulfillmentOrderToken,
            sourceOrderReferenceId = fulfillmentOrderToken.id,
        )

        assertThat(read(matchToken)).isEqualTo(mapOf(matchToken to FulfillmentInFlightCases(normalCases = 4L)))
    }

    private fun read(
        vararg tokens: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>,
    ): Map<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, FulfillmentInFlightCases> {
        return FulfillmentInFlightQuantityReader(transactor, clock)
            .sumUnshippedCasesByVendorMatch(tokens.toList())
    }

    private fun createRequest(
        vararg quantityByMatchToken: Pair<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, Long>,
        pushStatus: PushStatus = PushStatus.PUSHED,
        itemType: FulfillmentRequestItemType = FulfillmentRequestItemType.REGULAR,
        brandOrderState: BrandOrder.State = BrandOrder.State.PROCESSING,
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER> = Token.generate(),
        sourceOrderReferenceId: String = createBrandOrder(brandOrderState).id,
        fulfillmentStatus: FulfillmentStatus = FulfillmentStatus.PROCESSING,
    ): Token<FULFILLMENT_REQUEST> {
        return transactor.callPrimary { session ->
            val requestToken = requestFactory.create(
                session = session,
                fulfillmentOrderToken = fulfillmentOrderToken,
                shippingAddressToken = Token.generate<ADDRESS>(),
                startFulfillmentAt = clock.currentDateTime(),
                totalOrderValue = moneyOf(10_000, CurrencyUnit.USD.toString()),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                sourceOrderReferenceId = sourceOrderReferenceId,
                pushStatus = pushStatus,
                fulfillmentStatus = fulfillmentStatus,
            ).token
            for ((vendorMatchToken, quantity) in quantityByMatchToken) {
                itemFactory.create(
                    session = session,
                    fulfillmentRequestToken = requestToken,
                    fulfillmentProductVendorMatchToken = vendorMatchToken,
                    fulfillmentQuantity = quantity,
                    itemType = itemType,
                )
            }
            requestToken
        }
    }

    private fun createBrandOrder(state: BrandOrder.State): Token<BRAND_ORDER> {
        val brandOrderToken = Token.generate<BRAND_ORDER>()
        brandOrderConsumer.consumeBatch(
            listOf(
                BrandOrderEvent(
                    token = brandOrderToken,
                    retailerToken = Token.generate<RETAILER>(),
                    brandToken = Token.generate<BRAND>(),
                    state = state,
                    items = listOf(),
                    isPurchaseOrder = false,
                    isSampleOrder = false,
                    isElevateOrder = false,
                    version = 1,
                    createdAt = clock.currentDateTime(),
                    updatedAt = clock.currentDateTime(),
                    brandContactedAt = null,
                    shippedAt = null,
                    isInvoiceOrder = false,
                    shippingAddressCountry = Country.USA,
                    shipFromCountry = Country.USA,
                    brandDiscounts = listOf(),
                    deliveredAt = null,
                    fulfilledBy = BrandOrder.FulfilledBy.BRAND,
                ),
            ),
        )
        return brandOrderToken
    }
}
