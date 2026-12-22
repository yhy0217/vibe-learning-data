package com.faire.shipping.fulfillment.service

import com.faire.api.isConflict
import com.faire.api.isNotFound
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentContainerDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentItemDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentTestHelper
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private val NOW = DateTime(2026, 11, 2, 9, 0)
private val DELETED_AT = DateTime(2026, 11, 1, 10, 0)
private val BRAND_TOKEN = Token.generate<BRAND>()

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentDraftDeleterTest {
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
    private lateinit var fulfillmentInboundShipmentDraftDeleter: FulfillmentInboundShipmentDraftDeleter

    @Inject
    private lateinit var fulfillmentInboundShipmentDbSeeder: FulfillmentInboundShipmentDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentContainerDbSeeder: FulfillmentInboundShipmentContainerDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentItemDbSeeder: FulfillmentInboundShipmentItemDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentTestHelper: FulfillmentInboundShipmentTestHelper

    @Inject
    private lateinit var clock: TestClock

    @Before
    fun setUp() {
        clock.setNow(NOW)
    }

    @Test
    fun `delete soft-deletes only the shipment and leaves its containers and items as they are`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = BRAND_TOKEN)
        val containerToken = fulfillmentInboundShipmentContainerDbSeeder.seed(inboundShipmentToken = inboundShipmentToken)
        fulfillmentInboundShipmentItemDbSeeder.seed(inboundShipmentContainerToken = containerToken)

        delete(inboundShipmentToken)

        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) { assertThat(deletedAt).isEqualTo(NOW) }
        fulfillmentInboundShipmentTestHelper.assertStoredContainers(inboundShipmentToken) { assertThat(single().deletedAt).isNull() }
        fulfillmentInboundShipmentTestHelper.assertStoredItems(inboundShipmentToken) { assertThat(single().deletedAt).isNull() }
    }

    @Test
    fun `deleting an already deleted draft succeeds and keeps the first deletion time`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = BRAND_TOKEN, deletedAt = DELETED_AT)

        delete(inboundShipmentToken)

        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) { assertThat(deletedAt).isEqualTo(DELETED_AT) }
    }

    @Test
    fun `delete does not find another brand's draft`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = Token.generate())

        assertThatThrownBy { delete(inboundShipmentToken) }.isNotFound("Inbound shipment not found")
        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) { assertThat(deletedAt).isNull() }
    }

    @Test
    fun `delete refuses a shipment that was already submitted`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = BRAND_TOKEN, status = Status.SUBMITTED)

        assertThatThrownBy { delete(inboundShipmentToken) }.isConflict("Inbound shipment is SUBMITTED and can't be deleted")
        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) { assertThat(deletedAt).isNull() }
    }

    private fun delete(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
    ) {
        fulfillmentInboundShipmentDraftDeleter.delete(brandToken = BRAND_TOKEN, inboundShipmentToken = inboundShipmentToken)
    }
}
