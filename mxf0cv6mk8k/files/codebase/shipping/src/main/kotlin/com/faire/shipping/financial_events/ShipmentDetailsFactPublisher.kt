package com.faire.shipping.financial_events

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.toTokenOrNull
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.financial_event_facts.FinancialEventFactPublisher
import com.faire.financial_event_facts.FinancialEventFactRecorder
import com.faire.financial_event_facts.ShipmentDetailsFact
import com.faire.payments.financial_events.FinancialEvent
import com.faire.payments.financial_events.FinancialEventItem
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit.USD

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShipmentDetailsFactPublisher @Inject constructor(
    private val recorder: FinancialEventFactRecorder,
    settings: Settings,
    @CrdbDefaultCustom private val transactor: Transactor,
) : FinancialEventFactPublisher(settings) {
    override val factClass = ShipmentDetailsFact::class

    override fun recordItemFacts(eventItems: List<Pair<FinancialEvent, FinancialEventItem>>) {
        val factLines = eventItems.mapNotNull { (event, item) ->
            item.liableDbEntityToken?.id?.toTokenOrNull<SHIPMENT>()?.let { shipmentToken -> Triple(event, item, shipmentToken) }
        }
        if (factLines.isEmpty()) {
            return
        }
        val facts = getFacts(factLines.map { (_, _, shipmentToken) -> shipmentToken }.distinct())
        for ((event, item, shipmentToken) in factLines) {
            // TODO(VALP-591): Remove the payload from the recorder's idempotency key, so a retry after the shipment
            //  changes doesn't record a second fact for the same line.
            recorder.record(
                event = event,
                item = item,
                fact = facts.getValue(shipmentToken),
            )
        }
    }

    private fun getFacts(shipmentTokens: List<Token<SHIPMENT>>): Map<Token<SHIPMENT>, ShipmentDetailsFact> {
        return transactor.callReplicaReadOnly { session ->
            ShippingShipmentQueries.findByTokens(session, shipmentTokens)
                .associate { it.token to it.toShipmentDetailsFact() }
        }
    }

    private fun DbShippingShipment.toShipmentDetailsFact(): ShipmentDetailsFact {
        val brandCurrency = brandCurrency ?: USD
        return ShipmentDetailsFact(
            fulfillmentMethod = fulfillmentMethod,
            labelPurchasedBy = labelPurchasedBy,
            isShipWithFaire = isShipWithFaire,
            carrier = provider?.name,
            trackingCode = trackingCode,
            faireCostInUsd = faireCostCents?.let { moneyOf(it, USD) },
            faireCostInBrandCurrency = faireCostBrandMinor?.let { moneyOf(it, brandCurrency) },
            coveredCostShownToBrand = moneyOf(coveredCostShownBrandMinor, brandCurrency),
            reportedBrandCost = reportedCostBrandMinor?.let { moneyOf(it, brandCurrency) },
        )
    }
}
