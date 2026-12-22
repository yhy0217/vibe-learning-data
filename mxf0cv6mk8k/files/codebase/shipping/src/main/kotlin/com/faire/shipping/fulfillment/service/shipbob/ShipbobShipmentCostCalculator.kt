package com.faire.shipping.fulfillment.service.shipbob

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.data.FaireMoney
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentCost
import org.joda.money.CurrencyUnit

private val logger = Logger.getLogger(ProductArea.SHIPBOB)

/**
 * ShipBob typically bills Faire $3.00 to $3.20 per residential box. Faire uses this estimate in the
 * brand's shipment price, not as a separate charge. Recheck recent ShipBob invoices if rates change.
 */
private const val RESIDENTIAL_SURCHARGE_USD = 3.06

internal object ShipbobShipmentCostCalculator {
    fun billedAmount(
        cost: ShipbobShipmentCost,
        sourceOrder: ShipbobSourceOrder,
        estimateResidentialSurcharge: Boolean,
        carrier: String?,
        carrierService: String?,
    ): FaireMoney {
        val surchargeAmount = totalSurcharges(cost)
        val estimatedAmount = if (
            estimateResidentialSurcharge &&
            cost.residentialSurchargeMissing &&
            cost.currencyCode == CurrencyUnit.USD.code &&
            isEligibleFedExService(carrier, carrierService)
        ) {
            RESIDENTIAL_SURCHARGE_USD
        } else {
            0.0
        }
        logger.info(
            "Calculated ShipBob shipment cost",
            mapOf(
                "brandToken" to when (sourceOrder) {
                    is ShipbobSourceOrder.BrandOrder -> sourceOrder.brandToken.id
                    ShipbobSourceOrder.BatchedOrder -> "batched"
                },
                "baseAmount" to cost.amount.toString(),
                "surchargeAmount" to surchargeAmount.toString(),
                "estimatedResidentialSurcharge" to estimatedAmount.toString(),
            ),
        )
        return moneyOf(cost.amount + surchargeAmount + estimatedAmount, CurrencyUnit.of(cost.currencyCode))
    }

    /**
     * The [ShipBob billing analysis](https://github.com/Faire/backend/pull/329117) supports excluding
     * plain Ground and keeping Home Delivery, including labels like `GROUND_HOME_DELIVERY`.
     * This matches ShipBob's service labels, not a FedEx rate card. Recheck billed boxes if the labels change.
     */
    private fun isEligibleFedExService(carrier: String?, service: String?): Boolean {
        return carrier?.startsWith("FedEx", ignoreCase = true) == true && !service.isNullOrBlank() &&
            (!service.contains("ground", ignoreCase = true) || service.contains("home", ignoreCase = true))
    }

    private fun totalSurcharges(cost: ShipbobShipmentCost): Double {
        cost.surcharges.forEach { surcharge ->
            check(surcharge.currencyCode == cost.currencyCode) {
                "Surcharge currency ${surcharge.currencyCode} differs from shipping currency ${cost.currencyCode}"
            }
        }
        return cost.surcharges.sumOf { it.amount }
    }
}
