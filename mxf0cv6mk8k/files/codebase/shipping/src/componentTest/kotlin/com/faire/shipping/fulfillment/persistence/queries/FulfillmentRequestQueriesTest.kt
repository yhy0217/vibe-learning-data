package com.faire.shipping.fulfillment.persistence.queries

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.persistence.Transactor
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequest
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentShipment
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import com.faire.shipping.proto.FulfillmentRequest.FulfillmentStatus
import com.faire.shipping.proto.FulfillmentRequest.PushStatus
import com.faire.shipping.proto.FulfillmentShipmentStatus
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.util.concurrent.atomic.AtomicLong

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentRequestQueriesTest {
    @get:Rule
    val rule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            TestCrdbDefaultCustomModuleAddOn,
            FulfillmentEntitiesModule,
            ShippingOrdersEntitiesModule,
            ShippingCatalogsEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
        )
        .build()

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbFulfillmentRequestFactory: DbFulfillmentRequest.Factory

    @Inject
    private lateinit var dbFulfillmentShipmentFactory: DbFulfillmentShipment.Factory

    @Inject
    private lateinit var clock: TestClock

    private val externalOrderIdCounter = AtomicLong()

    @Test
    fun `returns pushed PROCESSING requests without shipments pushed before the cutoff`() {
        val stuckToken = createFulfillmentRequest()

        clock.advance(Duration.ofDays(6))

        assertThat(findStuckTokens(pushedBefore = clock.currentDateTime().minusDays(5)))
            .containsExactly(stuckToken)
    }

    @Test
    fun `excludes requests pushed after the cutoff`() {
        createFulfillmentRequest()

        assertThat(findStuckTokens(pushedBefore = clock.currentDateTime().minusDays(5))).isEmpty()
    }

    @Test
    fun `excludes requests that have a fulfillment shipment`() {
        val requestToken = createFulfillmentRequest()
        transactor.callPrimary { session ->
            dbFulfillmentShipmentFactory.create(
                session = session,
                fulfillmentRequestToken = requestToken,
                shipmentToken = Token.generate<SHIPMENT>(),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                externalShipmentId = "12345",
                fulfillmentShipmentStatus = FulfillmentShipmentStatus.AWAITING_CARRIER_PICKUP,
            )
        }

        clock.advance(Duration.ofDays(6))

        assertThat(findStuckTokens(pushedBefore = clock.currentDateTime().minusDays(5))).isEmpty()
    }

    @Test
    fun `excludes requests that are not pushed`() {
        createFulfillmentRequest(pushStatus = PushStatus.NOT_PUSHED, fulfillmentStatus = FulfillmentStatus.NOT_STARTED)
        createFulfillmentRequest(pushStatus = PushStatus.CANCELED)

        clock.advance(Duration.ofDays(6))

        assertThat(findStuckTokens(pushedBefore = clock.currentDateTime().minusDays(5))).isEmpty()
    }

    @Test
    fun `excludes requests that are no longer PROCESSING`() {
        createFulfillmentRequest(fulfillmentStatus = FulfillmentStatus.SHIPPED)

        clock.advance(Duration.ofDays(6))

        assertThat(findStuckTokens(pushedBefore = clock.currentDateTime().minusDays(5))).isEmpty()
    }

    @Test
    fun `includes requests in VENDOR_EXCEPTION so they can recover`() {
        val vendorExceptionToken = createFulfillmentRequest(fulfillmentStatus = FulfillmentStatus.VENDOR_EXCEPTION)

        clock.advance(Duration.ofDays(6))

        assertThat(findStuckTokens(pushedBefore = clock.currentDateTime().minusDays(5)))
            .containsExactly(vendorExceptionToken)
    }

    @Test
    fun `excludes requests for other vendors`() {
        createFulfillmentRequest(fulfillmentVendor = FulfillmentVendor.FULFILLMENT_VENDOR_UNKNOWN)

        clock.advance(Duration.ofDays(6))

        assertThat(findStuckTokens(pushedBefore = clock.currentDateTime().minusDays(5))).isEmpty()
    }

    @Test
    fun `excludes pushed requests with null pushedAt`() {
        createFulfillmentRequest(setPushedAt = false)

        clock.advance(Duration.ofDays(6))

        assertThat(findStuckTokens(pushedBefore = clock.currentDateTime().minusDays(5))).isEmpty()
    }

    @Test
    fun `returns oldest candidates first by pushedAt`() {
        val oldestToken = createFulfillmentRequest()
        clock.advance(Duration.ofHours(1))
        val newerToken = createFulfillmentRequest()

        clock.advance(Duration.ofDays(6))

        assertThat(findStuckTokens(pushedBefore = clock.currentDateTime().minusDays(5)))
            .containsExactly(oldestToken, newerToken)
    }

    private fun findStuckTokens(
        pushedBefore: DateTime,
    ): List<Token<FULFILLMENT_REQUEST>> {
        return transactor.callPrimaryReadOnly { session ->
            FulfillmentRequestQueries.findTokensStuckWithoutShipments(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                pushedBefore = pushedBefore,
            )
        }
    }

    private fun createFulfillmentRequest(
        fulfillmentVendor: FulfillmentVendor = FulfillmentVendor.SHIPBOB,
        pushStatus: PushStatus = PushStatus.PUSHED,
        fulfillmentStatus: FulfillmentStatus = FulfillmentStatus.PROCESSING,
        setPushedAt: Boolean = pushStatus == PushStatus.PUSHED,
    ): Token<FULFILLMENT_REQUEST> {
        return transactor.callPrimary { session ->
            dbFulfillmentRequestFactory.create(
                session = session,
                fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>(),
                shippingAddressToken = Token.generate<ADDRESS>(),
                startFulfillmentAt = clock.currentDateTime(),
                totalOrderValue = moneyOf(10_000, CurrencyUnit.USD.toString()),
                fulfillmentVendor = fulfillmentVendor,
                externalOrderId = externalOrderIdCounter.incrementAndGet().toString(),
                pushStatus = pushStatus,
                fulfillmentStatus = fulfillmentStatus,
                pushedAt = if (setPushedAt) clock.currentDateTime() else null,
            ).token
        }
    }
}
