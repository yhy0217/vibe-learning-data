package com.faire.shipments.event_consumers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_CARRIER
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.MultiRegionStrategy
import com.faire.core.event.TestEventBus
import com.faire.core.event.TestEventsModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.session.TestWriteModeAdjudicatorModule
import com.faire.shipments.BrandShippingCarrierEvent
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.persistence.ShippingCrdbReplicationEntitiesModule
import com.faire.shipping.persistence.entities.DbShippingBrandShippingCarrier
import com.faire.shipping.persistence.entities.DbShippingBrandShippingCarrierTable
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.Rule
import org.junit.Test

private val FEDEX = ShipmentCarrier.FEDEX
private val UPS = ShipmentCarrier.UPS
private val DELETED_AT = DateTime.parse("2026-09-08T12:00:00Z")

@TagProductArea(ProductArea.SHIPPING)
internal class ShippingBrandShippingCarrierBatchReplicatedEntityEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            ShippingCrdbReplicationEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
            TestWriteModeAdjudicatorModule,
            TestEventsModule(),
            BatchEventConsumerModule.create<ShippingBrandShippingCarrierBatchReplicatedEntityEventConsumer>(
                batchSize = 100,
                multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION,
                productArea = ProductArea.SHIPPING,
            ),
        )
        .build()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    @CrdbReadWrite
    private lateinit var transactor: Transactor

    @Test
    fun `consumeBatch writes a new carrier to the shipping CRDB table`() {
        val expectedToken = Token.generate<BRAND_SHIPPING_CARRIER>()
        val expectedBrandToken = Token.generate<BRAND>()

        publish(
            carrierEvent(
                token = expectedToken,
                version = 1,
                brandToken = expectedBrandToken,
                shipmentCarrier = FEDEX,
            ),
        )

        val saved = transactor.callPrimaryReadOnly { fetch(it, expectedToken) }
        with(saved) {
            assertThat(brandToken).isEqualTo(expectedBrandToken)
            assertThat(shipmentCarrier).isEqualTo(FEDEX)
            assertThat(deletedAt).isNull()
            assertThat(sourceVersion).isEqualTo(1L)
            assertThat(token).isEqualTo(expectedToken)
        }
    }

    @Test
    fun `consumeBatch updates the existing row when a higher version event arrives`() {
        val expectedToken = Token.generate<BRAND_SHIPPING_CARRIER>()
        val expectedBrandToken = Token.generate<BRAND>()
        publish(
            carrierEvent(
                token = expectedToken,
                version = 1,
                brandToken = expectedBrandToken,
                shipmentCarrier = FEDEX,
            ),
        )

        publish(
            carrierEvent(
                token = expectedToken,
                version = 2,
                brandToken = expectedBrandToken,
                shipmentCarrier = UPS,
                deletedAt = DELETED_AT,
            ),
        )

        val saved = transactor.callPrimaryReadOnly { fetch(it, expectedToken) }
        with(saved) {
            assertThat(shipmentCarrier).isEqualTo(UPS)
            assertThat(deletedAt).isEqualTo(DELETED_AT)
            assertThat(sourceVersion).isEqualTo(2L)
        }
    }

    @Test
    fun `consumeBatch ignores a stale event with a lower version than the stored row`() {
        val expectedToken = Token.generate<BRAND_SHIPPING_CARRIER>()
        val expectedBrandToken = Token.generate<BRAND>()
        publish(
            carrierEvent(
                token = expectedToken,
                version = 2,
                brandToken = expectedBrandToken,
                shipmentCarrier = UPS,
            ),
        )

        publish(
            carrierEvent(
                token = expectedToken,
                version = 1,
                brandToken = Token.generate<BRAND>(),
                shipmentCarrier = FEDEX,
                deletedAt = DELETED_AT,
            ),
        )

        val saved = transactor.callPrimaryReadOnly { fetch(it, expectedToken) }
        with(saved) {
            assertThat(brandToken).isEqualTo(expectedBrandToken)
            assertThat(shipmentCarrier).isEqualTo(UPS)
            assertThat(deletedAt).isNull()
            assertThat(sourceVersion).isEqualTo(2L)
        }
    }

    private fun publish(event: BrandShippingCarrierEvent) {
        eventBus.simulatePublish(event)
    }

    private fun fetch(
        session: ReadSession,
        token: Token<BRAND_SHIPPING_CARRIER>,
    ): DbShippingBrandShippingCarrier {
        return session.createYawnCriteria(DbShippingBrandShippingCarrierTable) {
            addEq(it.token, token)
        }.uniqueResult()!!
    }

    private fun carrierEvent(
        token: Token<BRAND_SHIPPING_CARRIER>,
        version: Long,
        brandToken: Token<BRAND>,
        shipmentCarrier: ShipmentCarrier,
        deletedAt: DateTime? = null,
    ): BrandShippingCarrierEvent {
        return BrandShippingCarrierEvent(
            token = token,
            version = version,
            brandToken = brandToken,
            shipmentCarrier = shipmentCarrier,
            deletedAt = deletedAt,
        )
    }
}
