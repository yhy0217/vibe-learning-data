package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.proto.shipping.GetInboundShipmentStatusCountsResponse.StatusCount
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
internal class FulfillmentInboundShipmentStatusCounterTest {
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
    private lateinit var fulfillmentInboundShipmentStatusCounter: FulfillmentInboundShipmentStatusCounter

    @Inject
    private lateinit var fulfillmentInboundShipmentDbSeeder: FulfillmentInboundShipmentDbSeeder

    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `counts every known status for the brand and fills missing ones with zero`() {
        repeat(2) { fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken, status = Status.DRAFT) }
        fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken, status = Status.AWAITING)

        assertThat(fulfillmentInboundShipmentStatusCounter.count(brandToken).statusCounts).containsExactlyElementsOf(
            (Status.entries - Status.STATUS_UNKNOWN).map { status ->
                StatusCount(
                    status = status,
                    count = when (status) {
                        Status.DRAFT -> 2L
                        Status.AWAITING -> 1L
                        else -> 0L
                    },
                )
            },
        )
    }
}
