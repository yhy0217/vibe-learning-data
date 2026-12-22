package com.faire.shipments.event_consumers

import com.faire.common.Token
import com.faire.common.TokenType.TRACKED_DATA_SHIPPING_RATE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.session.TestWriteModeAdjudicatorModule
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipments.TrackedDataShippingRate.AddressSource
import com.faire.shipments.TrackedDataShippingRate.ServiceChoice
import com.faire.shipments.TrackedDataShippingRateEvent
import com.faire.shipping.persistence.ShippingCrdbReplicationEntitiesModule
import com.faire.shipping.persistence.entities.DbShippingTrackedDataShippingRateTable
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.Rule
import org.junit.Test

private const val GROUND = "GROUND"
private const val NEXT_DAY = "NEXT_DAY"
private const val EXPRESS = "EXPRESS"

@TagProductArea(ProductArea.SHIPPING)
@DisableInjectorCache
internal class ShippingTrackedDataShippingRateBatchReplicatedEntityEventConsumerTest {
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
    private lateinit var consumer: ShippingTrackedDataShippingRateBatchReplicatedEntityEventConsumer

    @Inject
    @CrdbReadWrite
    private lateinit var transactor: Transactor

    @Test
    fun `consumeBatch writes a new tracked shipping rate to the shipping CRDB table`() {
        val event = rateEvent(token = Token.generate(), version = 1, service = GROUND)

        consumer.consumeBatch(listOf(event))

        assertMapped(event)
    }

    @Test
    fun `consumeBatch updates the existing row when a higher version event arrives`() {
        val token = Token.generate<TRACKED_DATA_SHIPPING_RATE>()
        consumer.consumeBatch(listOf(rateEvent(token = token, version = 1, service = GROUND)))

        val updated = rateEvent(token = token, version = 2, service = NEXT_DAY).copy(
            brandOrderToken = Token.generate(),
            shipmentToken = Token.generate(),
            shipFromAddressToken = Token.generate(),
            shipFromAddressSource = AddressSource.BRAND_ORIGIN_MATCHED,
            rateCostCents = 2_000L,
            rateCurrency = CurrencyUnit.CAD,
            listRateCostCents = 2_100L,
            listRateCurrency = CurrencyUnit.CAD,
            retailRateCostCents = 2_200L,
            retailRateCurrency = CurrencyUnit.CAD,
            faireRateCostCents = 2_300L,
            faireRateCurrency = CurrencyUnit.CAD,
            uninflatedRateCostCents = 2_400L,
            uninflatedRateCurrency = CurrencyUnit.CAD,
            carrier = ShipmentCarrier.FEDEX,
            brandCarrier = ShipmentCarrier.DHL_ECOMMERCE,
            brandService = EXPRESS,
            serviceChoice = ServiceChoice.CHEAPEST_SERVICE_OTHER_CARRIER,
        )
        consumer.consumeBatch(listOf(updated))

        assertMapped(updated)
    }

    @Test
    fun `consumeBatch ignores a stale event with a lower version than the stored row`() {
        val token = Token.generate<TRACKED_DATA_SHIPPING_RATE>()
        val current = rateEvent(token = token, version = 2, service = NEXT_DAY)
        consumer.consumeBatch(listOf(current))

        consumer.consumeBatch(listOf(rateEvent(token = token, version = 1, service = GROUND)))

        assertMapped(current)
    }

    private fun assertMapped(event: TrackedDataShippingRateEvent) {
        val dbSaved = transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbShippingTrackedDataShippingRateTable) {
                addEq(it.token, event.token)
            }.uniqueResult()!!
        }

        with(dbSaved) {
            assertThat(token).isEqualTo(event.token)
            assertThat(sourceVersion).isEqualTo(event.version)
            assertThat(brandOrderToken).isEqualTo(event.brandOrderToken)
            assertThat(shipmentToken).isEqualTo(event.shipmentToken)
            assertThat(shipFromAddressToken).isEqualTo(event.shipFromAddressToken)
            assertThat(shipFromAddressSource).isEqualTo(event.shipFromAddressSource)
            assertThat(rateCostCents).isEqualTo(event.rateCostCents)
            assertThat(rateCurrency).isEqualTo(event.rateCurrency)
            assertThat(listRateCostCents).isEqualTo(event.listRateCostCents)
            assertThat(listRateCurrency).isEqualTo(event.listRateCurrency)
            assertThat(retailRateCostCents).isEqualTo(event.retailRateCostCents)
            assertThat(retailRateCurrency).isEqualTo(event.retailRateCurrency)
            assertThat(faireRateCostCents).isEqualTo(event.faireRateCostCents)
            assertThat(faireRateCurrency).isEqualTo(event.faireRateCurrency)
            assertThat(uninflatedRateCostCents).isEqualTo(event.uninflatedRateCostCents)
            assertThat(uninflatedRateCurrency).isEqualTo(event.uninflatedRateCurrency)
            assertThat(carrier).isEqualTo(event.carrier)
            assertThat(service).isEqualTo(event.service)
            assertThat(brandCarrier).isEqualTo(event.brandCarrier)
            assertThat(brandService).isEqualTo(event.brandService)
            assertThat(serviceChoice).isEqualTo(event.serviceChoice)
        }
    }

    private fun rateEvent(
        token: Token<TRACKED_DATA_SHIPPING_RATE>,
        version: Long,
        service: String,
    ): TrackedDataShippingRateEvent {
        return TrackedDataShippingRateEvent(
            token = token,
            version = version,
            brandOrderToken = Token.generate(),
            shipmentToken = Token.generate(),
            shipFromAddressToken = Token.generate(),
            shipFromAddressSource = AddressSource.BRAND_ORDER,
            rateCostCents = 1_000L,
            rateCurrency = CurrencyUnit.USD,
            listRateCostCents = 1_100L,
            listRateCurrency = CurrencyUnit.USD,
            retailRateCostCents = 1_200L,
            retailRateCurrency = CurrencyUnit.USD,
            faireRateCostCents = 1_300L,
            faireRateCurrency = CurrencyUnit.USD,
            uninflatedRateCostCents = 1_400L,
            uninflatedRateCurrency = CurrencyUnit.USD,
            carrier = ShipmentCarrier.UPS,
            service = service,
            brandCarrier = ShipmentCarrier.FEDEX,
            brandService = GROUND,
            serviceChoice = ServiceChoice.EXACT_SERVICE,
        )
    }
}
