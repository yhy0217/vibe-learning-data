package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.FULFILLMENT_SHIPMENT
import com.faire.core.env.FakeEnvModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.persistence.Transactor
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.persistence.FulfillmentShipmentDbSeeder
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentShipmentQueries
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentPushStore.SavedBoxDelivery
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import com.faire.shipping.proto.FulfillmentShipmentStatus
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobShipmentPushStoreTest {
    @get:Rule
    val rule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            TestCrdbDefaultCustomModuleAddOn,
            FulfillmentEntitiesModule,
            ShippingOrdersEntitiesModule,
            ShippingCatalogsEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
            FakeEnvModule,
        )
        .build()

    @Inject
    private lateinit var store: ShipbobShipmentPushStore

    @Inject
    private lateinit var fulfillmentShipmentDbSeeder: FulfillmentShipmentDbSeeder

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    private val deliveredAt = DateTime.parse("2026-11-20T15:30:00Z")

    @Test
    fun `marks a saved box delivered and keeps the delivery to forward`() {
        val savedBoxToken = fulfillmentShipmentDbSeeder.seedUnlinked(Token.generate(), externalShipmentId = "101")

        val delivery = store.markSavedBoxDelivered("101", deliveredAt)

        assertThat(delivery).isEqualTo(SavedBoxDelivery.MARKED)
        assertThat(status(savedBoxToken)).isEqualTo(FulfillmentShipmentStatus.DELIVERED)
        assertThat(pendingDeliveredAtMillis(savedBoxToken)).isEqualTo(deliveredAt.millis)
    }

    @Test
    fun `reports a box that was already linked and leaves it alone`() {
        val linkedBoxToken = fulfillmentShipmentDbSeeder.seedLinked(Token.generate(), externalShipmentId = "101")

        val delivery = store.markSavedBoxDelivered("101", deliveredAt)

        assertThat(delivery).isEqualTo(SavedBoxDelivery.ALREADY_LINKED)
        assertThat(status(linkedBoxToken)).isEqualTo(FulfillmentShipmentStatus.AWAITING_CARRIER_PICKUP)
        assertThat(pendingDeliveredAtMillis(linkedBoxToken)).isNull()
    }

    @Test
    fun `reports a box that was never saved`() {
        assertThat(store.markSavedBoxDelivered("101", deliveredAt))
            .isEqualTo(SavedBoxDelivery.NOT_SAVED)
    }

    @Test
    fun `loads requests with a pending delivery on a linked box into the backlog`() {
        val savedBoxRequestToken = Token.generate<FULFILLMENT_REQUEST>()
        val pendingDeliveryRequestToken = Token.generate<FULFILLMENT_REQUEST>()
        val savedBoxToken = fulfillmentShipmentDbSeeder.seedUnlinked(savedBoxRequestToken)
        fulfillmentShipmentDbSeeder.seedLinkedWithPendingDelivery(pendingDeliveryRequestToken)
        fulfillmentShipmentDbSeeder.seedLinked(Token.generate())

        val backlog = store.loadBacklog(pageSize = 10)

        assertThat(backlog.fulfillmentRequestTokens)
            .containsExactlyInAnyOrder(savedBoxRequestToken, pendingDeliveryRequestToken)
        assertThat(backlog.oldestPushableBoxCreatedAt?.millis).isEqualTo(createdAtMillis(savedBoxToken))
        assertThat(backlog.pushableBoxCount).isEqualTo(1)
        assertThat(backlog.pendingDeliveryBoxCount).isEqualTo(1)
    }

    @Test
    fun `loads every page of the backlog`() {
        val firstRequestToken = Token.generate<FULFILLMENT_REQUEST>()
        val secondRequestToken = Token.generate<FULFILLMENT_REQUEST>()
        val pendingDeliveryRequestTokens = List(3) { Token.generate<FULFILLMENT_REQUEST>() }
        fulfillmentShipmentDbSeeder.seedUnlinked(firstRequestToken)
        fulfillmentShipmentDbSeeder.seedUnlinked(firstRequestToken)
        fulfillmentShipmentDbSeeder.seedUnlinked(secondRequestToken)
        for (pendingDeliveryRequestToken in pendingDeliveryRequestTokens) {
            fulfillmentShipmentDbSeeder.seedLinkedWithPendingDelivery(pendingDeliveryRequestToken)
        }

        val backlog = store.loadBacklog(pageSize = 2)

        assertThat(backlog.fulfillmentRequestTokens).containsExactlyInAnyOrderElementsOf(
            listOf(firstRequestToken, secondRequestToken) + pendingDeliveryRequestTokens,
        )
        assertThat(backlog.pushableBoxCount).isEqualTo(3)
        assertThat(backlog.pendingDeliveryBoxCount).isEqualTo(3)
    }

    private fun createdAtMillis(fulfillmentShipmentToken: Token<FULFILLMENT_SHIPMENT>): Long {
        return transactor.callPrimaryReadOnly { session ->
            FulfillmentShipmentQueries.findByToken(session, fulfillmentShipmentToken).createdAt.millis
        }
    }

    private fun pendingDeliveredAtMillis(fulfillmentShipmentToken: Token<FULFILLMENT_SHIPMENT>): Long? {
        return transactor.callPrimaryReadOnly { session ->
            FulfillmentShipmentQueries.findByToken(session, fulfillmentShipmentToken).pendingDeliveredAt?.millis
        }
    }

    private fun status(fulfillmentShipmentToken: Token<FULFILLMENT_SHIPMENT>): FulfillmentShipmentStatus? {
        return transactor.callPrimaryReadOnly { session ->
            FulfillmentShipmentQueries.findByToken(session, fulfillmentShipmentToken).fulfillmentShipmentStatus
        }
    }
}
