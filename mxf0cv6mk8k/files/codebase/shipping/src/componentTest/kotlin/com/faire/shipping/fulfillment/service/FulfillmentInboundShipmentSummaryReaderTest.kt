package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.proto.shipping.InboundShipmentCreatedVia.CreatedVia
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.endpoint.GetInboundShipmentSummaryRPCAction
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentDbSeeder
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import com.faire.shipping.proto.GetInboundShipmentSummaryRpcRequest
import com.faire.shipping.proto.GetInboundShipmentSummaryRpcResponse
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.LocalDate
import org.junit.Rule
import org.junit.Test

private val ALL_STATUSES: List<Status> = Status.entries - Status.STATUS_UNKNOWN

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentSummaryReaderTest {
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
    private lateinit var fulfillmentInboundShipmentSummaryReader: FulfillmentInboundShipmentSummaryReader

    @Inject
    private lateinit var fulfillmentInboundShipmentDbSeeder: FulfillmentInboundShipmentDbSeeder

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `counts only shipments in the requested statuses and none when no statuses are requested`() {
        val brandToken = Token.generate<BRAND>()
        for (status in ALL_STATUSES) {
            fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken, status = status)
        }

        assertThat(fulfillmentInboundShipmentSummaryReader.read(brandToken, listOf(Status.SUBMITTED, Status.ARRIVED)))
            .isEqualTo(GetInboundShipmentSummaryRpcResponse(inboundShipmentCount = 2))
        assertThat(fulfillmentInboundShipmentSummaryReader.read(brandToken, listOf()))
            .isEqualTo(GetInboundShipmentSummaryRpcResponse(inboundShipmentCount = 0))
    }

    @Test
    fun `summarizes requested shipments across channels and omits undated rows from the date range`() {
        val brandToken = Token.generate<BRAND>()
        fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            status = Status.AWAITING,
            createdVia = CreatedVia.BRAND_PORTAL,
        )
        fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            status = Status.AWAITING,
            createdVia = CreatedVia.VENDOR_PORTAL,
            expectedArrivalDate = LocalDate(2026, 12, 20),
        )
        fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            status = Status.RECEIVING,
            createdVia = CreatedVia.BRAND_PORTAL,
            expectedArrivalDate = LocalDate(2026, 12, 1),
        )
        fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            status = Status.CANCELLED,
            expectedArrivalDate = LocalDate(2026, 11, 1),
        )

        val action = GetInboundShipmentSummaryRPCAction(fulfillmentInboundShipmentSummaryReader)
        val response = action.GetInboundShipmentSummary(
            GetInboundShipmentSummaryRpcRequest(
                brandToken = brandToken.id,
                statuses = listOf(Status.AWAITING, Status.RECEIVING),
            ),
        )

        assertThat(response).isEqualTo(
            GetInboundShipmentSummaryRpcResponse(
                inboundShipmentCount = 3,
                earliestExpectedArrivalDate = "2026-12-01",
                latestExpectedArrivalDate = "2026-12-20",
            ),
        )
    }

    @Test
    fun `ignores deleted shipments and other brands`() {
        val brandToken = Token.generate<BRAND>()
        fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            status = Status.AWAITING,
            deletedAt = clock.currentDateTime(),
            expectedArrivalDate = LocalDate(2026, 12, 1),
        )
        fulfillmentInboundShipmentDbSeeder.seed(status = Status.AWAITING, expectedArrivalDate = LocalDate(2026, 12, 1))

        assertThat(fulfillmentInboundShipmentSummaryReader.read(brandToken, ALL_STATUSES))
            .isEqualTo(GetInboundShipmentSummaryRpcResponse(inboundShipmentCount = 0))
    }
}
