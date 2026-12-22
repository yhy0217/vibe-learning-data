package com.faire.shipments.shipping_rates.data

import com.faire.common.toCurrencyUnit
import com.faire.core.money.moneyOf
import com.faire.core.money.sumByFaireMoney
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShipmentPricingPolicyType
import com.faire.proto.data.ShipmentPricingPolicyType.MARGIN_PRICING_POLICY
import com.faire.proto.data.ShipmentPricingPolicyType.SHIPMENT_PRICING_POLICY_TYPE_UNKNOWN
import com.faire.proto.data.ShipmentPricingPolicyType.USER_FUNDED_SHIPPING_PRICING_POLICY
import com.faire.proto.data.ShipmentPricingPolicyType.VOLUME_PRICING_POLICY
import com.faire.proto.data.ShippingApiVendor
import org.joda.money.CurrencyUnit

internal data class ShippingRateOrder(
    val apiVendor: ShippingApiVendor,
    val apiVendorOrderId: String,
    val carrier: String,
    val service: String,
    val shippableParcels: List<ShippableParcel>,
    val shippingAndHandlingCost: FaireMoney?,
    private val options: Map<String, String?>,
) {
    val incoterm: String? = options[OPTION_INCOTERM]
    private val currency: CurrencyUnit?
        get() = shippableParcels.firstOrNull()?.faireNonAdjustedCost?.currency?.toCurrencyUnit()
    val cost: FaireMoney
        get() = shippableParcels.sumByFaireMoney(currency!!) { it.faireNonAdjustedCost }
    val faireNonAdjustedUnInflatedCost: FaireMoney
        get() = shippableParcels.sumByFaireMoney(currency!!) { it.faireNonAdjustedUnInflatedCost }
    private val faireAdjustedCostWithUserFundedShippingPricingPolicyCurrency: CurrencyUnit?
        get() = shippableParcels.firstOrNull()
            ?.faireAdjustedCostWithUserFundedShippingPricingPolicy?.currency?.toCurrencyUnit()
    val faireAdjustedCostWithUserFundedShippingPricingPolicy: FaireMoney
        get() = shippableParcels.sumByFaireMoney(
            currency = faireAdjustedCostWithUserFundedShippingPricingPolicyCurrency!!,
        ) { shippableParcel ->
            shippableParcel.faireAdjustedCostWithUserFundedShippingPricingPolicy
                ?: moneyOf(0, faireAdjustedCostWithUserFundedShippingPricingPolicyCurrency!!)
        }
    private val listCurrency: CurrencyUnit?
        get() = shippableParcels.firstOrNull()?.listCost?.currency?.toCurrencyUnit()
    val listCost: FaireMoney
        get() = shippableParcels.sumByFaireMoney(listCurrency!!) {
            it.listCost ?: moneyOf(0, listCurrency!!)
        }
    private val retailCurrency: CurrencyUnit?
        get() = shippableParcels.firstOrNull()?.retailCost?.currency?.toCurrencyUnit()
    val retailCost: FaireMoney
        get() = shippableParcels.sumByFaireMoney(retailCurrency!!) {
            it.retailCost ?: moneyOf(0, retailCurrency!!)
        }

    companion object {
        const val OPTION_INCOTERM = "incoterm"
        const val OPTION_DELIVERY_CONFIRMATION = "delivery_confirmation"
    }
}

internal fun ShippingRateOrder.getShippingLabelCost(
    shipmentPricingPolicyType: ShipmentPricingPolicyType,
): FaireMoney? {
    return when (shipmentPricingPolicyType) {
        USER_FUNDED_SHIPPING_PRICING_POLICY -> faireAdjustedCostWithUserFundedShippingPricingPolicy
        MARGIN_PRICING_POLICY, VOLUME_PRICING_POLICY, SHIPMENT_PRICING_POLICY_TYPE_UNKNOWN -> null
    }
}
