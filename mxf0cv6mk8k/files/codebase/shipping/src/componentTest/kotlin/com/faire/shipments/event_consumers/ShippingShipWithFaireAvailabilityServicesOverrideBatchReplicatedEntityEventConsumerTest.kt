package com.faire.shipments.event_consumers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.SHIP_WITH_FAIRE_AVAILABILITY_SERVICES_OVERRIDE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.session.TestWriteModeAdjudicatorModule
import com.faire.shipments.ShipWithFaireAvailabilityServicesOverrideEvent
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.persistence.ShippingCrdbReplicationEntitiesModule
import com.faire.shipping.persistence.entities.DbShippingShipWithFaireAvailabilityServicesOverrideTable
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.Rule
import org.junit.Test

private const val UPS = "UPS"
private const val FEDEX = "FedEx"
private const val SECOND_DAY_AIR = "2ndDayAir"
private const val FEDEX_2_DAY = "FEDEX_2_DAY"
private val DELETED_AT = DateTime.parse("2026-09-15T12:00:00Z")

@TagProductArea(ProductArea.SHIPPING)
@DisableInjectorCache
internal class ShippingShipWithFaireAvailabilityServicesOverrideBatchReplicatedEntityEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            ShippingCrdbReplicationEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
            TestWriteModeAdjudicatorModule,
        )
        .build()

    @Inject
    private lateinit var consumer:
        ShippingShipWithFaireAvailabilityServicesOverrideBatchReplicatedEntityEventConsumer

    @Inject
    @CrdbReadWrite
    private lateinit var transactor: Transactor

    @Test
    fun `consumeBatch writes a new override to the shipping CRDB table`() {
        val event = overrideEvent(
            token = Token.generate(),
            version = 1,
            brandToken = Token.generate(),
            carrier = UPS,
            service = SECOND_DAY_AIR,
        )

        consumer.consumeBatch(listOf(event))

        assertMapped(event)
    }

    @Test
    fun `consumeBatch updates the existing row when a higher version event arrives`() {
        val token = Token.generate<SHIP_WITH_FAIRE_AVAILABILITY_SERVICES_OVERRIDE>()
        val brandToken = Token.generate<BRAND>()
        val initial = overrideEvent(
            token = token,
            version = 1,
            brandToken = brandToken,
            carrier = UPS,
            service = SECOND_DAY_AIR,
        )
        consumer.consumeBatch(listOf(initial))

        val updated = overrideEvent(
            token = token,
            version = 2,
            brandToken = brandToken,
            carrier = FEDEX,
            service = FEDEX_2_DAY,
            deletedAt = DELETED_AT,
        )
        consumer.consumeBatch(listOf(updated))

        assertMapped(updated)
    }

    @Test
    fun `consumeBatch ignores a stale event with a lower version than the stored row`() {
        val token = Token.generate<SHIP_WITH_FAIRE_AVAILABILITY_SERVICES_OVERRIDE>()
        val current = overrideEvent(
            token = token,
            version = 2,
            brandToken = Token.generate(),
            carrier = FEDEX,
            service = FEDEX_2_DAY,
        )
        consumer.consumeBatch(listOf(current))

        val stale = overrideEvent(
            token = token,
            version = 1,
            brandToken = Token.generate(),
            carrier = UPS,
            service = SECOND_DAY_AIR,
            deletedAt = DELETED_AT,
        )
        consumer.consumeBatch(listOf(stale))

        assertMapped(current)
    }

    private fun assertMapped(event: ShipWithFaireAvailabilityServicesOverrideEvent) {
        val saved = transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbShippingShipWithFaireAvailabilityServicesOverrideTable) {
                addEq(it.token, event.token)
            }.uniqueResult()!!
        }

        with(saved) {
            assertThat(token).isEqualTo(event.token)
            assertThat(sourceVersion).isEqualTo(event.version)
            assertThat(brandToken).isEqualTo(event.brandToken)
            assertThat(carrier).isEqualTo(event.carrier)
            assertThat(service).isEqualTo(event.service)
            assertThat(deletedAt).isEqualTo(event.deletedAt)
        }
    }

    private fun overrideEvent(
        token: Token<SHIP_WITH_FAIRE_AVAILABILITY_SERVICES_OVERRIDE>,
        version: Long,
        brandToken: Token<BRAND>,
        carrier: String,
        service: String,
        deletedAt: DateTime? = null,
    ): ShipWithFaireAvailabilityServicesOverrideEvent {
        return ShipWithFaireAvailabilityServicesOverrideEvent(
            token = token,
            version = version,
            brandToken = brandToken,
            carrier = carrier,
            service = service,
            deletedAt = deletedAt,
        )
    }
}
