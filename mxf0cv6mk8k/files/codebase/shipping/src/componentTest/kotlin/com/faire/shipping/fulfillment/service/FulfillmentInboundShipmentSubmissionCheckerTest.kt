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
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentDbSeeder
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentSubmissionCheckerTest {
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
    private lateinit var fulfillmentInboundShipmentSubmissionChecker: FulfillmentInboundShipmentSubmissionChecker

    @Inject
    private lateinit var fulfillmentInboundShipmentDbSeeder: FulfillmentInboundShipmentDbSeeder

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `counts a Faire-created shipment as submitted from SUBMITTED onwards but not as a draft, failed or cancelled`() {
        val submittedOrLaterStatuses = setOf(
            Status.SUBMITTED,
            Status.AWAITING,
            Status.ARRIVED,
            Status.RECEIVING,
            Status.COMPLETED_WITHOUT_DISCREPANCIES,
            Status.COMPLETED_WITH_DISCREPANCIES,
        )

        val brandsByStatus = (Status.entries - Status.STATUS_UNKNOWN).associateWith { status ->
            val brandWithOnlyThisStatus = Token.generate<BRAND>()
            fulfillmentInboundShipmentDbSeeder.seed(
                brandToken = brandWithOnlyThisStatus,
                status = status,
                createdVia = CreatedVia.BRAND_PORTAL,
            )
            brandWithOnlyThisStatus
        }

        assertThat(brandsByStatus.entries).allSatisfy { (status, brandWithOnlyThisStatus) ->
            assertThat(fulfillmentInboundShipmentSubmissionChecker.hasSubmittedInboundShipment(brandWithOnlyThisStatus))
                .`as`(status.name)
                .isEqualTo(status in submittedOrLaterStatuses)
        }
    }

    @Test
    fun `ignores shipments synced from the vendor and deleted shipments`() {
        val brandToken = Token.generate<BRAND>()
        fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            status = Status.AWAITING,
            createdVia = CreatedVia.VENDOR_PORTAL,
        )
        fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            status = Status.SUBMITTED,
            createdVia = CreatedVia.BRAND_PORTAL,
            deletedAt = clock.currentDateTime(),
        )

        assertThat(fulfillmentInboundShipmentSubmissionChecker.hasSubmittedInboundShipment(brandToken)).isFalse()
    }
}
