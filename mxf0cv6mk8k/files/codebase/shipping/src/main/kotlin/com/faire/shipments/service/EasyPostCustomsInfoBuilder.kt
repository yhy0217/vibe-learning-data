package com.faire.shipments.service

import com.faire.address.Country
import com.faire.address.containsAllCountries
import com.faire.common.nullIfEmpty
import com.faire.core.protos.toUnit
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.FaireMoney
import com.faire.proto.easypost.EasyPostCustomsInfo
import com.faire.proto.easypost.EasyPostCustomsItem
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.shipments.CustomsInfoNotRequiredReason
import com.faire.shipments.CustomsInfoRequirement
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.getCustomsInfoRequirementForShippingDestination
import com.faire.shipments.shipping_rates.data.CustomsItemData
import kotlin.math.floor

/**
 * Builds the EasyPost customs info for a shipment.
 *
 * Intra-EU shipments need no customs items, and are sent with an empty item list so that UPS and DHL accept them.
 * FedEx rejects those requests with `COMMODITIES.REQUIRED`, so when a FedEx account is among the request's carrier
 * accounts intra-EU shipments carry at least one item: the order's customs items, or a placeholder when there are none.
 */
internal object EasyPostCustomsInfoBuilder {
    private const val PLACEHOLDER_ITEM_DESCRIPTION = "customs_item_description"
    private const val PLACEHOLDER_ITEM_WEIGHT_OUNCES = 1.0
    private const val WEIGHT_PRECISION = 100.0

    // EasyPost rejects a customs item weight of 0.
    private const val MIN_ITEM_WEIGHT_OUNCES = 0.01

    fun build(
        customsItemData: List<CustomsItemData>,
        fromAddress: ExpandedAddress,
        toAddress: ExpandedAddress,
        contentsExplanation: String?,
        currencyCode: String,
        isFedExAvailable: Boolean,
        firstParcelWeight: Weight?,
    ): EasyPostCustomsInfo? {
        val isIntraEuShipment = fromAddress.country != toAddress.country && isIntraEu(fromAddress, toAddress)
        if (customsItemData.isEmpty() && !isIntraEuShipment) {
            return null
        }

        val restrictionComments: MutableList<String> = mutableListOf()
        // display EORI for UPS commercial invoice
        if (toAddress.displayEORI != null) {
            restrictionComments.add(toAddress.displayEORI!!)
        }

        val customsItems = when {
            // Canary Islands origins are intra-EU by country but still require customs info, so they keep their items.
            isFedExAvailable && isCustomsInfoNotRequiredWithinEu(fromAddress, toAddress) ->
                getIntraEuItemsForFedEx(customsItemData, fromAddress, currencyCode, firstParcelWeight)
            // Do not require tariff code for intra EU order and shipment
            isCustomsInfoNotRequiredWithinEu(fromAddress, toAddress) -> listOf()
            else -> customsItemData.map { it.toEasyPostCustomsItem() }
        }

        return EasyPostCustomsInfo(
            contents_type = "merchandise",
            contents_explanation = contentsExplanation,
            restriction_type = "none",
            eel_pfc = "NOEEI 30.37(a)",
            customs_items = customsItems,
            restriction_comments = restrictionComments.joinToString(separator = " | ").nullIfEmpty(),
        )
    }

    private fun getIntraEuItemsForFedEx(
        customsItemData: List<CustomsItemData>,
        fromAddress: ExpandedAddress,
        currencyCode: String,
        firstParcelWeight: Weight?,
    ): List<EasyPostCustomsItem> {
        val items = customsItemData.ifEmpty { listOf(placeholderItem(fromAddress, currencyCode)) }
            .map { it.toEasyPostCustomsItem() }
        return fitWithinParcelWeight(items, firstParcelWeight)
    }

    private fun placeholderItem(fromAddress: ExpandedAddress, currencyCode: String): CustomsItemData = CustomsItemData(
        description = PLACEHOLDER_ITEM_DESCRIPTION,
        quantity = 1,
        value = FaireMoney(amountCents = 1, currency = currencyCode),
        weight = Weight(weightValue = PLACEHOLDER_ITEM_WEIGHT_OUNCES, weightUnit = MassUnit.OUNCES),
        hsTariffNumber = null,
        itemIdentifier = "1",
        originCountry = fromAddress.countryCode,
    )

    /**
     * FedEx rejects a purchase when the customs items weigh more than the parcel they are attached to, so scale the
     * item weights down proportionally when they do.
     */
    private fun fitWithinParcelWeight(
        items: List<EasyPostCustomsItem>,
        parcelWeight: Weight?,
    ): List<EasyPostCustomsItem> {
        val parcelOunces = parcelWeight?.toUnit(MassUnit.OUNCES)?.weightValue ?: return items
        val itemsOunces = items.sumOf { (it.weight ?: 0f).toDouble() }
        if (itemsOunces <= parcelOunces || itemsOunces == 0.0) return items

        // Leave room for the minimum weight so clamped items can't push the total back above the parcel weight.
        val scale = (parcelOunces - MIN_ITEM_WEIGHT_OUNCES * items.size).coerceAtLeast(0.0) / itemsOunces
        return items.map { item ->
            val scaledOunces = maxOf(
                floor((item.weight ?: 0f) * scale * WEIGHT_PRECISION) / WEIGHT_PRECISION,
                MIN_ITEM_WEIGHT_OUNCES,
            )
            item.copy(weight = scaledOunces.toFloat())
        }
    }

    private fun isCustomsInfoNotRequiredWithinEu(fromAddress: ExpandedAddress, toAddress: ExpandedAddress): Boolean {
        val requirement = getCustomsInfoRequirementForShippingDestination(
            toCountry = toAddress.country,
            fromCountry = fromAddress.country,
            fromPostalCode = fromAddress.address.postalCode,
            toPostalCode = toAddress.address.postalCode,
        )
        return requirement ==
            CustomsInfoRequirement.NotRequired(CustomsInfoNotRequiredReason.INTRA_EUROPEAN_UNION_SHIPMENT)
    }

    fun isIntraEu(fromAddress: ExpandedAddress, toAddress: ExpandedAddress): Boolean {
        val fromCountry = Country.fromIsoCode(fromAddress.countryCode) ?: return false
        val toCountry = Country.fromIsoCode(toAddress.countryCode) ?: return false
        return CountryGroup.EUROPEAN_UNION.containsAllCountries(fromCountry, toCountry)
    }
}
