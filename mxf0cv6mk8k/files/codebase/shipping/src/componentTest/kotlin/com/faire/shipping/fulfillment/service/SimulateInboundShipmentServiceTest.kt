package com.faire.shipping.fulfillment.service

import com.faire.api.isNotFound
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.fulfillment.staging_simulation.SimulateInboundShipmentService
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentContainerDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentItemDbSeeder
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class SimulateInboundShipmentServiceTest {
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
    private lateinit var service: SimulateInboundShipmentService

    @Inject
    private lateinit var shipments: FulfillmentInboundShipmentDbSeeder

    @Inject
    private lateinit var containers: FulfillmentInboundShipmentContainerDbSeeder

    @Inject
    private lateinit var items: FulfillmentInboundShipmentItemDbSeeder

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `pages active items only for the selected brand and shipment`() {
        val brand = Token.generate<BRAND>()
        val token = shipments.seed(brandToken = brand)
        val container = containers.seed(token)
        val expected = (1..101).map { index -> items.seed(container, vendorInventoryId = index.toString()).id }.sorted()
        val deleted = items.seed(container, vendorInventoryId = "102", deletedAt = clock.currentDateTime())
        items.seed(containers.seed(shipments.seed(brandToken = brand)), vendorInventoryId = "103")

        assertThatThrownBy { service.items(Token.generate(), token, afterItemToken = null) }
            .isNotFound("Inbound shipment not found")
        val first = service.items(brand, token, afterItemToken = null)
        with(first) {
            assertThat(items.map { it.inboundShipmentItemToken }).containsExactlyElementsOf(expected.take(100))
            assertThat(nextItemToken).isEqualTo(expected[99])
        }
        val second = service.items(brand, token, first.nextItemToken!!.toToken<FULFILLMENT_INBOUND_SHIPMENT_ITEM>())
        with(second) {
            assertThat(items.map { it.inboundShipmentItemToken }).containsExactly(expected.last())
            assertThat(nextItemToken).isNull()
        }
        assertThat((first.items + second.items).map { it.inboundShipmentItemToken }).doesNotContain(deleted.id)
    }
}
