package com.faire.vendor.shipbob.jobs

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND_ORDER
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
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentEventJob
import com.faire.shipping.fulfillment.jobs.ShipbobWebhookTopic
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequest
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentShipment
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentRequestQueries
import com.faire.shipping.fulfillment.service.FakeFulfillmentShipmentEventsService
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentPushStore
import com.faire.shipping.fulfillment.service.shipbob.createShipbobShipmentPayload
import com.faire.shipping.proto.FulfillmentRequest.FulfillmentStatus
import com.faire.shipping.proto.FulfillmentRequest.PushStatus
import com.faire.shipping.proto.FulfillmentShipmentStatus
import com.faire.shipping.proto.FulfillmentVendor
import io.mockk.mockk
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobShipmentEventJobHandlerExceptionTest {
    @get:Rule
    val rule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            TestCrdbDefaultCustomModuleAddOn,
            FulfillmentEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
        )
        .build()

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var dbFulfillmentRequestFactory: DbFulfillmentRequest.Factory

    @Inject
    private lateinit var dbFulfillmentShipmentFactory: DbFulfillmentShipment.Factory

    private val handler by lazy {
        ShipbobShipmentEventJobHandler(
            fulfillmentShipmentEventsService = FakeFulfillmentShipmentEventsService(),
            clock = clock,
            shipbobShipmentPushStore = mockk<ShipbobShipmentPushStore>(relaxed = true),
            transactor = transactor,
        )
    }

    @Test
    fun `moves a brand order request to exception when ShipBob reports an exception`() {
        val requestToken = createPushedRequest(
            sourceOrderReferenceId = Token.generate<BRAND_ORDER>().id,
        )

        handler.handle(exceptionJobFor(requestToken))

        assertThat(fulfillmentStatusOf(requestToken)).isEqualTo(FulfillmentStatus.VENDOR_EXCEPTION)
    }

    @Test
    fun `leaves a batched request in processing when ShipBob reports an exception`() {
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val requestToken = createPushedRequest(
            fulfillmentOrderToken = fulfillmentOrderToken,
            sourceOrderReferenceId = fulfillmentOrderToken.id,
        )

        handler.handle(exceptionJobFor(requestToken))

        assertThat(fulfillmentStatusOf(requestToken)).isEqualTo(FulfillmentStatus.PROCESSING)
    }

    @Test
    fun `moves a request to exception when ShipBob reports a shipment on hold`() {
        val requestToken = createPushedRequest(
            sourceOrderReferenceId = Token.generate<BRAND_ORDER>().id,
        )

        handler.handle(
            ShipbobShipmentEventJob(
                topic = ShipbobWebhookTopic.SHIPMENT_ON_HOLD,
                payload = createShipbobShipmentPayload(referenceId = requestToken.id),
            ),
        )

        assertThat(fulfillmentStatusOf(requestToken)).isEqualTo(FulfillmentStatus.VENDOR_EXCEPTION)
    }

    @Test
    fun `leaves a request in processing when a shipment already exists`() {
        val requestToken = createPushedRequest(
            sourceOrderReferenceId = Token.generate<BRAND_ORDER>().id,
        )
        transactor.callPrimary { session ->
            dbFulfillmentShipmentFactory.create(
                session = session,
                fulfillmentRequestToken = requestToken,
                shipmentToken = Token.generate<SHIPMENT>(),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                fulfillmentShipmentStatus = FulfillmentShipmentStatus.AWAITING_CARRIER_PICKUP,
            )
        }

        handler.handle(exceptionJobFor(requestToken))

        assertThat(fulfillmentStatusOf(requestToken)).isEqualTo(FulfillmentStatus.PROCESSING)
    }

    private fun exceptionJobFor(requestToken: Token<FULFILLMENT_REQUEST>): ShipbobShipmentEventJob {
        return ShipbobShipmentEventJob(
            topic = ShipbobWebhookTopic.SHIPMENT_EXCEPTION,
            payload = createShipbobShipmentPayload(referenceId = requestToken.id),
        )
    }

    private fun createPushedRequest(
        sourceOrderReferenceId: String,
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER> = Token.generate(),
    ): Token<FULFILLMENT_REQUEST> {
        return transactor.callPrimary { session ->
            dbFulfillmentRequestFactory.create(
                session = session,
                fulfillmentOrderToken = fulfillmentOrderToken,
                shippingAddressToken = Token.generate<ADDRESS>(),
                startFulfillmentAt = clock.currentDateTime(),
                totalOrderValue = moneyOf(10_000, "USD"),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                sourceOrderReferenceId = sourceOrderReferenceId,
                pushStatus = PushStatus.PUSHED,
                fulfillmentStatus = FulfillmentStatus.PROCESSING,
                pushedAt = clock.currentDateTime(),
            ).token
        }
    }

    private fun fulfillmentStatusOf(requestToken: Token<FULFILLMENT_REQUEST>): FulfillmentStatus {
        return transactor.callReplicaReadOnly { session ->
            FulfillmentRequestQueries.findByToken(session, requestToken).fulfillmentStatus
        }
    }
}
