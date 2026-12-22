package com.faire.shipping.financial_events

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.SCHEDULED_PICKUP
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.money.sumByFaireMoney
import com.faire.core.time.TestClock
import com.faire.financial_event_facts.FakeFinancialEventFactRecorder
import com.faire.financial_event_facts.FinancialEventFactRecorder
import com.faire.financial_event_facts.ShipmentDetailsFact
import com.faire.financial_event_facts.factType
import com.faire.financial_events.FinancialEventItemType
import com.faire.financial_events.FinancialEventType
import com.faire.financial_events.FinancialEventType.BRAND_BRAND_ORDER_SHIPPED
import com.faire.financial_events.FinancialEventType.BRAND_SHIPPING_COST_UPDATED
import com.faire.financial_events.FinancialEventType.RETAILER_BRAND_ORDER_SHIPPED
import com.faire.payments.financial_event_facts.FinancialEventFactSource
import com.faire.payments.financial_events.FinancialEvent
import com.faire.payments.financial_events.FinancialEventCreatedEvent
import com.faire.payments.financial_events.FinancialEventItem
import com.faire.payments.settings.FinancialEventFactSettings
import com.faire.persistence.Transactor
import com.faire.proto.data.Shipment.FulfillmentMethod
import com.faire.proto.data.Shipment.LabelPurchasedBy
import com.faire.settings.SettingsMutator
import com.faire.shipments.ShipmentCarrier
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.google.inject.Module
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val TRACKING_CODE = "1Z999AA10123456784"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class ShipmentDetailsFactPublisherTest {
    @MiskTestModule
    private val module = object : Module by Modules.override(TestShippingAppModule()).with(
        object : KAbstractModule() {
            override fun configure() {
                bind<FinancialEventFactRecorder>().to<FakeFinancialEventFactRecorder>()
            }
        },
    ) {}

    @Inject
    private lateinit var publisher: ShipmentDetailsFactPublisher

    @Inject
    private lateinit var financialEventFactRecorder: FakeFinancialEventFactRecorder

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(
            FinancialEventFactSettings.FINANCIAL_EVENT_FACTS_ENABLED,
            setOf(ShipmentDetailsFact::class.factType.name),
        )
    }

    @Test
    fun `records the shipment's details only on SHIPMENT lines with a shipment token of a brand shipped event`() {
        val shipmentToken = createShipment()
        val event = brandOrderEvent(
            BRAND_BRAND_ORDER_SHIPPED,
            line(FinancialEventItemType.COMMISSION, liableToken = null),
            line(FinancialEventItemType.SHIPMENT, liableToken = shipmentToken),
            line(FinancialEventItemType.SHIPMENT, liableToken = Token.generate<SCHEDULED_PICKUP>()),
            line(FinancialEventItemType.SHIPMENT, liableToken = null),
        )

        publisher.consumeBatch(listOf(FinancialEventCreatedEvent(event)))

        assertThat(financialEventFactRecorder.recordedFacts).containsExactly(
            FakeFinancialEventFactRecorder.RecordedFact(
                event = event,
                item = event.eventItems[1],
                fact = ShipmentDetailsFact(
                    fulfillmentMethod = FulfillmentMethod.SHIP_WITH_FAIRE,
                    labelPurchasedBy = LabelPurchasedBy.FAIRE,
                    isShipWithFaire = true,
                    carrier = ShipmentCarrier.UPS.name,
                    trackingCode = TRACKING_CODE,
                    faireCostInUsd = moneyOf(12_34L, USD),
                    faireCostInBrandCurrency = moneyOf(16_00L, CAD),
                    coveredCostShownToBrand = moneyOf(20_00L, CAD),
                    reportedBrandCost = moneyOf(9_00L, CAD),
                ),
                source = FinancialEventFactSource.LIVE,
            ),
        )
    }

    @Test
    fun `records the shipment's details on SHIPMENT lines of events other than shipped events`() {
        val shipmentToken = createShipment()
        val event = brandOrderEvent(
            BRAND_SHIPPING_COST_UPDATED,
            line(FinancialEventItemType.SHIPMENT, liableToken = shipmentToken),
        )

        publisher.consumeBatch(listOf(FinancialEventCreatedEvent(event)))

        assertThat(financialEventFactRecorder.recordedFacts.map { it.event to it.item })
            .containsExactly(event to event.eventItems.single())
    }

    @Test
    fun `records nothing when the fact isn't enabled`() {
        settingsMutator.writeSingleValue(FinancialEventFactSettings.FINANCIAL_EVENT_FACTS_ENABLED, setOf())
        val shipmentToken = createShipment()

        publisher.consumeBatch(
            listOf(
                brandOrderEvent(
                    RETAILER_BRAND_ORDER_SHIPPED,
                    line(FinancialEventItemType.SHIPMENT, liableToken = shipmentToken),
                ),
            ).map(::FinancialEventCreatedEvent),
        )

        assertThat(financialEventFactRecorder.recordedFacts).isEmpty()
    }

    private fun createShipment(): Token<SHIPMENT> {
        return transactor.callPrimary { session ->
            dbShipmentFactory.create(
                session = session,
                dbBrandCurrency = CAD,
                provider = ShipmentCarrier.UPS,
                trackingCode = TRACKING_CODE,
                isShipWithFaire = true,
                fulfillmentMethod = FulfillmentMethod.SHIP_WITH_FAIRE,
                labelPurchasedBy = LabelPurchasedBy.FAIRE,
                brandOwnerToken = Token.generate<BRAND>(),
            ).apply {
                faireCostCents = 12_34L
                faireCostBrandMinor = 16_00L
                coveredCostShownBrandMinor = 20_00L
                reportedCostBrandMinor = 9_00L
            }.token
        }
    }

    private fun line(itemType: FinancialEventItemType, liableToken: Token<*>?): FinancialEventItem {
        return FinancialEventItem(
            eventItemType = itemType,
            liableDbEntityToken = liableToken,
            amount = moneyOf(1_00L, USD),
        )
    }

    private fun brandOrderEvent(eventType: FinancialEventType, vararg lines: FinancialEventItem): FinancialEvent {
        val brandOrderToken = Token.generate<BRAND_ORDER>()
        return FinancialEvent(
            idempotenceToken = "$eventType:${brandOrderToken.id}",
            brandToken = Token.generate<BRAND>(),
            brandOrderToken = brandOrderToken,
            eventType = eventType,
            amount = lines.toList().sumByFaireMoney(USD) { it.amount },
            transactedAt = clock.currentDateTime(),
            emittedAt = clock.currentDateTime(),
            eventItems = lines.toList(),
        )
    }
}
