package com.faire.shipping.fulfillment.persistence.queries

import com.faire.api.isIllegalStateException
import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_SHIPMENT
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.persistence.Transactor
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.persistence.FulfillmentShipmentDbSeeder
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentShipmentPushExclusionReason
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentShipmentQueries.PageCursor
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import com.faire.shipping.proto.FulfillmentShipmentStatus
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Rule
import org.junit.Test
import java.time.Duration

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentShipmentQueriesTest {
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
    private lateinit var fulfillmentShipmentDbSeeder: FulfillmentShipmentDbSeeder

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `finds pushable boxes oldest first`() {
        val oldest = fulfillmentShipmentDbSeeder.seedUnlinked(Token.generate())
        clock.advance(Duration.ofHours(1))
        val newer = fulfillmentShipmentDbSeeder.seedUnlinked(Token.generate())
        fulfillmentShipmentDbSeeder.seedLinked(Token.generate())
        fulfillmentShipmentDbSeeder.seedExcluded(
            fulfillmentRequestToken = Token.generate(),
            reason = FulfillmentShipmentPushExclusionReason.TRACKING_CODE_IN_USE,
        )
        fulfillmentShipmentDbSeeder.seedUnlinked(
            fulfillmentRequestToken = Token.generate(),
            fulfillmentVendor = FulfillmentVendor.FULFILLMENT_VENDOR_UNKNOWN,
        )

        assertThat(findPushable(maxResults = 10)).containsExactly(oldest, newer)
        assertThat(findPushable(maxResults = 1)).containsExactly(oldest)
    }

    @Test
    fun `pages through pushable boxes after a cursor, breaking creation time ties by token`() {
        val sameSecond = List(3) { fulfillmentShipmentDbSeeder.seedUnlinked(Token.generate()) }.sortedBy { it.id }
        clock.advance(Duration.ofHours(1))
        val newer = fulfillmentShipmentDbSeeder.seedUnlinked(Token.generate())

        val firstPage = findPushable(maxResults = 2)
        val secondPage = findPushable(maxResults = 2, after = cursorAt(firstPage.last()))

        assertThat(firstPage).containsExactly(sameSecond[0], sameSecond[1])
        assertThat(secondPage).containsExactly(sameSecond[2], newer)
        assertThat(findPushable(maxResults = 2, after = cursorAt(newer))).isEmpty()
    }

    @Test
    fun `finds linked boxes with a pending delivery, oldest first`() {
        val oldest = fulfillmentShipmentDbSeeder.seedLinkedWithPendingDelivery(Token.generate())
        clock.advance(Duration.ofHours(1))
        val newer = fulfillmentShipmentDbSeeder.seedLinkedWithPendingDelivery(Token.generate())
        fulfillmentShipmentDbSeeder.seedLinked(Token.generate())
        fulfillmentShipmentDbSeeder.seedUnlinkedWithPendingDelivery(Token.generate())
        fulfillmentShipmentDbSeeder.seedLinkedWithPendingDelivery(
            fulfillmentRequestToken = Token.generate(),
            fulfillmentVendor = FulfillmentVendor.FULFILLMENT_VENDOR_UNKNOWN,
        )

        assertThat(findLinkedWithPendingDelivery(maxResults = 10)).containsExactly(oldest, newer)
        assertThat(findLinkedWithPendingDelivery(maxResults = 1)).containsExactly(oldest)
        assertThat(findLinkedWithPendingDelivery(maxResults = 10, after = cursorAt(oldest))).containsExactly(newer)
    }

    @Test
    fun `saves unlinked boxes awaiting carrier pickup`() {
        val token = fulfillmentShipmentDbSeeder.seedUnlinked(Token.generate())

        val saved = transactor.callPrimaryReadOnly { session -> FulfillmentShipmentQueries.findByToken(session, token) }

        assertThat(saved.isLinked).isFalse()
        assertThat(saved.fulfillmentShipmentStatus).isEqualTo(FulfillmentShipmentStatus.AWAITING_CARRIER_PICKUP)
    }

    @Test
    fun `records why a saved box was excluded from the push`() {
        val token = fulfillmentShipmentDbSeeder.seedExcluded(
            fulfillmentRequestToken = Token.generate(),
            reason = FulfillmentShipmentPushExclusionReason.CANCELLED_BY_VENDOR,
        )

        val excluded = transactor.callPrimaryReadOnly { session -> FulfillmentShipmentQueries.findByToken(session, token) }

        assertThat(excluded.pushExclusionReason).isEqualTo(FulfillmentShipmentPushExclusionReason.CANCELLED_BY_VENDOR)
    }

    @Test
    fun `throws when excluding a linked box from the push`() {
        val shipmentToken = Token.generate<SHIPMENT>()
        val token = fulfillmentShipmentDbSeeder.seedLinked(Token.generate(), shipmentToken = shipmentToken)

        assertThatThrownBy {
            transactor.callPrimary { session ->
                FulfillmentShipmentQueries.findByToken(session, token).excludeFromPush(
                    FulfillmentShipmentPushExclusionReason.CANCELLED_BY_VENDOR,
                )
            }
        }.isIllegalStateException("Fulfillment shipment ${token.id} is already linked to shipment ${shipmentToken.id}")
    }

    private fun cursorAt(fulfillmentShipmentToken: Token<FULFILLMENT_SHIPMENT>): PageCursor {
        return transactor.callPrimaryReadOnly { session ->
            val fulfillmentShipment = FulfillmentShipmentQueries.findByToken(session, fulfillmentShipmentToken)
            PageCursor(fulfillmentShipment.createdAt, fulfillmentShipment.token)
        }
    }

    private fun findPushable(maxResults: Int, after: PageCursor? = null): List<Token<FULFILLMENT_SHIPMENT>> {
        return transactor.callPrimaryReadOnly { session ->
            FulfillmentShipmentQueries.findPushable(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                after = after,
                maxResults = maxResults,
            ).map { it.token }
        }
    }

    private fun findLinkedWithPendingDelivery(
        maxResults: Int,
        after: PageCursor? = null,
    ): List<Token<FULFILLMENT_SHIPMENT>> {
        return transactor.callPrimaryReadOnly { session ->
            FulfillmentShipmentQueries.findLinkedWithPendingDelivery(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                after = after,
                maxResults = maxResults,
            ).map { it.token }
        }
    }
}
