package com.faire.catalogs.bulk_products.service

import com.faire.core.protos.findPrice
import com.faire.proto.data.ProductOption
import com.faire.proto.iso3166.ISO3166Alpha3.USA

internal object ProductOptionMerger {
    fun combineWithExistingOptions(
        existingOptions: List<ProductOption>,
        parsedOptions: List<ProductOption>,
    ): List<ProductOption> {
        val matchedOptions = existingOptions.map { option ->
            val modifiedOption = parsedOptions.firstOrNull { it.key() == option.key() }
            if (modifiedOption != null) {
                option.copy(
                    brandCode = modifiedOption.brandCode,
                    gtin = modifiedOption.gtin,
                    wholesalePriceCents = modifiedOption.findPrice(USA)?.wholesalePrice?.amountCents,
                    retailPriceCents = modifiedOption.findPrice(USA)?.retailPrice?.amountCents,
                    prices = modifiedOption.prices,
                    lifecycleState = modifiedOption.lifecycleState,
                    images = modifiedOption.images,
                    hasTesters = modifiedOption.hasTesters,
                    tariffCode = modifiedOption.tariffCode,
                    measurements = modifiedOption.measurements,
                    caseMeasurements = modifiedOption.caseMeasurements,
                    backorderedUntilDate = modifiedOption.backorderedUntilDate,
                    availableUnits = modifiedOption.availableUnits,

                    orderabilityType = modifiedOption.orderabilityType,
                    expectedShipDate = modifiedOption.expectedShipDate,
                    expectedShipWindowDays = modifiedOption.expectedShipWindowDays,
                    stopSellingAt = modifiedOption.stopSellingAt,
                )
            } else {
                option
            }
        }

        val addedOptions = parsedOptions.filterNot { option ->
            matchedOptions.any { it.key() == option.key() }
        }
        return matchedOptions + addedOptions
    }
}
