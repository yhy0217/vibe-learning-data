package com.faire.shop_integration.faire.brand.catalog

import com.faire.shop_integration.converters.ShopifyToFaireProductPriceConverter
import com.faire.shop_integration.converters.toBigDecimalWithScale
import com.faire.shop_integration.faire.brand.catalog.DbPriceConversionSetting.Companion.DEFAULT_SOURCE_OF_TRUTH_PRICE_PERCENTAGE

internal data class PriceConversionSetting(
    val retailPricePercentage: Long,
    val wholesalePricePercentage: Long,
) {
    internal fun toPercentages(): ShopifyToFaireProductPriceConverter.Percentages {
        return ShopifyToFaireProductPriceConverter.Percentages(
            retailPricePercentage = retailPricePercentage.toBigDecimalWithScale(),
            wholesalePricePercentage = wholesalePricePercentage.toBigDecimalWithScale(),
        )
    }

    fun isRetailPriceSourceOfTruth(): Boolean = retailPricePercentage == DEFAULT_SOURCE_OF_TRUTH_PRICE_PERCENTAGE
    fun isWholesalePriceSourceOfTruth(): Boolean = wholesalePricePercentage == DEFAULT_SOURCE_OF_TRUTH_PRICE_PERCENTAGE
}

internal fun DbPriceConversionSetting.toDataObject(): PriceConversionSetting {
    return PriceConversionSetting(
        retailPricePercentage = retail_price_percentage,
        wholesalePricePercentage = wholesale_price_percentage,
    )
}
