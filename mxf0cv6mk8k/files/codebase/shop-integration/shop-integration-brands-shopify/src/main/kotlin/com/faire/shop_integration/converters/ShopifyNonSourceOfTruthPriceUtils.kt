package com.faire.shop_integration.converters

import com.faire.core.money.moneyOf
import com.faire.persistence.ReadSession
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOptionPrice
import com.faire.shop_integration.faire.brand.catalog.PriceConversionSetting

internal object ShopifyNonSourceOfTruthPriceUtils {
    fun getNonSotPriceOrFallback(
        session: ReadSession,
        dbExistingFairePrice: DbFaireBrandProductOptionPrice?,
        computedPrice: InternalProductOption.Price,
        currencyCode: String?,
        priceConversionSetting: PriceConversionSetting,
        minRatio: Double,
        maxRatio: Double,
    ): InternalProductOption.Price {
        val isRetailSot = priceConversionSetting.isRetailPriceSourceOfTruth()
        val existingNonSotCents = if (isRetailSot) {
            dbExistingFairePrice?.wholesalePriceCents
        } else {
            dbExistingFairePrice?.retailPriceCents
        }

        // Treat zero or null as missing to fall back to computed price
        if (existingNonSotCents == null || existingNonSotCents <= 0L || currencyCode == null) {
            return computedPrice
        }

        val sotCents = if (isRetailSot) {
            computedPrice.retailPrice?.amountCents
        } else {
            computedPrice.wholesalePrice?.amountCents
        }

        // If computed SOT price is invalid, fall back to computed price
        if (sotCents == null || sotCents <= 0L) {
            return computedPrice
        }

        // Ratio is always retail/wholesale for margin bounds comparison
        val retailCents = if (isRetailSot) sotCents else existingNonSotCents
        val wholesaleCents = if (isRetailSot) existingNonSotCents else sotCents
        val ratio = retailCents.toDouble() / wholesaleCents.toDouble()

        val nonSotPrice = if (ratio in minRatio..maxRatio) {
            moneyOf(existingNonSotCents, currencyCode)
        } else {
            if (isRetailSot) computedPrice.wholesalePrice else computedPrice.retailPrice
        }

        return InternalProductOption.Price(
            retailPrice = if (isRetailSot) computedPrice.retailPrice else nonSotPrice,
            wholesalePrice = if (isRetailSot) nonSotPrice else computedPrice.wholesalePrice,
        )
    }
}
