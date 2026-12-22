package com.faire.shipping.fulfillment.service.shipbob

import com.faire.api.ApiException
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.persistence.Transactor
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.persistence.FulfillmentShipmentDbSeeder
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequest
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.fulfillment.service.FakeFulfillmentShipmentEventsService
import com.faire.shipping.fulfillment.service.FulfillmentShipmentEventsService
import com.faire.shipping.fulfillment.service.FulfillmentShipmentEventsService.ShippedFulfillmentShipment
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentShipmentCreator.RefusalType
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentShipmentCreator.ShipmentOutcome
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobFulfillmentShipmentCreatorTest {
    @get:Rule
    val rule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            TestCrdbDefaultCustomModuleAddOn,
            FulfillmentEntitiesModule,
            ShippingOrdersEntitiesModule,
            ShippingCatalogsEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
            FakeFulfillmentShipmentEventsModule,
        )
        .build()

    private object FakeFulfillmentShipmentEventsModule : KAbstractModule() {
        override fun configure() {
            bind<FulfillmentShipmentEventsService>().to<FakeFulfillmentShipmentEventsService>()
        }
    }

    @Inject
    private lateinit var creator: ShipbobFulfillmentShipmentCreator

    @Inject
    private lateinit var fulfillmentShipmentEventsService: FakeFulfillmentShipmentEventsService

    @Inject
    private lateinit var fulfillmentShipmentDbSeeder: FulfillmentShipmentDbSeeder

    @Inject
    private lateinit var dbFulfillmentRequestFactory: DbFulfillmentRequest.Factory

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()

    @Test
    fun `creates only the boxes that are not linked yet`() {
        val fulfillmentRequestToken = seedFulfillmentRequest(sourceOrderReferenceId = Token.generate<BRAND_ORDER>().id)
        fulfillmentShipmentDbSeeder.seedLinked(fulfillmentRequestToken, externalShipmentId = "101")

        val outcomes = createShipments(fulfillmentRequestToken, listOf("101", "102"))

        val created = fulfillmentShipmentEventsService.getCreatedShipments().single()
        assertThat(created.externalShipmentId).isEqualTo("102")
        assertThat(outcomes).isEqualTo(mapOf("102" to ShipmentOutcome.Linked(created.createdToken)))
    }

    @Test
    fun `returns no outcomes when every box is already linked`() {
        val fulfillmentRequestToken = seedFulfillmentRequest(sourceOrderReferenceId = Token.generate<BRAND_ORDER>().id)
        fulfillmentShipmentDbSeeder.seedLinked(fulfillmentRequestToken, externalShipmentId = "101")

        val outcomes = createShipments(fulfillmentRequestToken, listOf("101"))

        assertThat(fulfillmentShipmentEventsService.getCreatedShipments()).isEmpty()
        assertThat(outcomes).isEmpty()
    }

    @Test
    fun `keeps creating boxes after the backend refuses earlier ones`() {
        val fulfillmentRequestToken = seedFulfillmentRequest(sourceOrderReferenceId = Token.generate<BRAND_ORDER>().id)
        val brandOrderRefusal = badRequest("FBF shipment creation refused for brand order b_1 in state CANCELED")
        val updateRejection = badRequest("Updates not allowed to existing FBF shipments")
        val trackingCodeInUse = badRequest("Tracking code 1Z103 was used for another order")
        fulfillmentShipmentEventsService.throwExceptionForExternalShipmentId("101", brandOrderRefusal)
        fulfillmentShipmentEventsService.throwExceptionForExternalShipmentId("102", updateRejection)
        fulfillmentShipmentEventsService.throwExceptionForExternalShipmentId("103", trackingCodeInUse)

        val outcomes = createShipments(fulfillmentRequestToken, listOf("101", "102", "103", "104"))

        val created = fulfillmentShipmentEventsService.getCreatedShipments().single()
        assertThat(outcomes).isEqualTo(
            mapOf(
                "101" to ShipmentOutcome.Refused(RefusalType.BRAND_ORDER_STATE, brandOrderRefusal),
                "102" to ShipmentOutcome.Refused(RefusalType.SHIPMENT_UPDATE_REJECTED, updateRejection),
                "103" to ShipmentOutcome.Refused(RefusalType.TRACKING_CODE_IN_USE, trackingCodeInUse),
                "104" to ShipmentOutcome.Linked(created.createdToken),
            ),
        )
    }

    @Test
    fun `refuses a box for a brand order fulfilled outside FBF and logs an error`() {
        val fulfillmentRequestToken = seedFulfillmentRequest(sourceOrderReferenceId = Token.generate<BRAND_ORDER>().id)
        val mixedMethods = badRequest("Cannot mix fulfillment methods. Brand order contains non-FBF shipments.")
        fulfillmentShipmentEventsService.throwExceptionForExternalShipmentId("101", mixedMethods)

        val outcomes = createShipments(fulfillmentRequestToken, listOf("101"))

        assertThat(outcomes).isEqualTo(
            mapOf("101" to ShipmentOutcome.Refused(RefusalType.FULFILLED_OUTSIDE_FBF, mixedMethods)),
        )
        assertThat(TestErrorAppender.takeLastMessage()).isEqualTo(RefusalType.FULFILLED_OUTSIDE_FBF.logMessage)
    }

    @Test
    fun `rethrows backend errors that are not refusals`() {
        val fulfillmentRequestToken = seedFulfillmentRequest(sourceOrderReferenceId = Token.generate<BRAND_ORDER>().id)
        val unexpected = ApiException.externalException(statusCode = 500, message = "boom")
        fulfillmentShipmentEventsService.throwExceptionForExternalShipmentId("101", unexpected)

        assertThatThrownBy { createShipments(fulfillmentRequestToken, listOf("101", "102")) }.isSameAs(unexpected)
    }

    @Test
    fun `tries a combined create for a batched request with several boxes`() {
        val fulfillmentRequestToken = seedFulfillmentRequest(sourceOrderReferenceId = fulfillmentOrderToken.id)

        val outcomes = createShipments(fulfillmentRequestToken, listOf("101", "102"))

        assertThat(fulfillmentShipmentEventsService.getBackendShipmentsCalls()).containsExactly(
            FakeFulfillmentShipmentEventsService.BackendShipmentsCall(
                fulfillmentOrderToken = fulfillmentOrderToken,
                fulfillmentRequestToken = fulfillmentRequestToken,
                externalShipmentIds = listOf("101", "102"),
            ),
        )
        assertThat(outcomes.values).allMatch { it is ShipmentOutcome.Linked }
        assertThat(outcomes.keys).containsExactly("101", "102")
    }

    private fun createShipments(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        externalShipmentIds: List<String>,
    ): Map<String, ShipmentOutcome> = creator.createShipments(
        fulfillmentRequestToken = fulfillmentRequestToken,
        fulfillmentOrderToken = fulfillmentOrderToken,
        shipmentsToCreate = externalShipmentIds.map { externalShipmentId ->
            ShippedFulfillmentShipment(
                externalShipmentId = externalShipmentId,
                trackingNumber = "1Z$externalShipmentId",
                carrier = "UPS",
                fulfillmentPrice = moneyOf(500, "USD"),
                shippedFulfillmentProductIdentifiers = listOf(),
            )
        },
    )

    private fun seedFulfillmentRequest(sourceOrderReferenceId: String): Token<FULFILLMENT_REQUEST> =
        transactor.callPrimary { session ->
            dbFulfillmentRequestFactory.create(
                session = session,
                fulfillmentOrderToken = fulfillmentOrderToken,
                shippingAddressToken = Token.generate<ADDRESS>(),
                startFulfillmentAt = clock.currentDateTime(),
                totalOrderValue = moneyOf(10_000, "USD"),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                sourceOrderReferenceId = sourceOrderReferenceId,
            ).token
        }

    private fun badRequest(message: String): ApiException =
        ApiException.externalException(statusCode = 400, message = message)
}
