package com.faire.shop_integration.shopify_sales_channel

import com.faire.persistence.ReadSession
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import org.joda.money.CurrencyUnit

internal object BrandPosProductOptionValidator {
    /**
     * Returns a set of validation errors that prohibits the pos product option to be published on Faire.
     */
    fun validate(
        session: ReadSession,
        dbPosProductOption: DbPosProductOption,
        faireBrandShopCurrency: CurrencyUnit,
    ): Set<ValidationError> {
        val errors = mutableSetOf<ValidationError>()

        val dbPrices = dbPosProductOption.prices.filterNot { it.deleted }
        if (dbPrices.isEmpty()) {
            errors.add(ValidationError.MISSING_PRICE)
        } else {
            if (dbPrices.any { it.price_minor <= 0 }) {
                errors.add(ValidationError.NON_POSITIVE_PRICE)
            }

            val hasValidCurrency = dbPrices.any { dbPrice ->
                dbPrice.currency_code == CurrencyUnit.USD.toString() || dbPrice.currency_code == faireBrandShopCurrency.code
            }
            if (!hasValidCurrency) {
                errors.add(ValidationError.CURRENCY_MISMATCH)
            }
        }

        return errors
    }

    enum class ValidationError {
        MISSING_PRICE,
        NON_POSITIVE_PRICE,
        CURRENCY_MISMATCH,
    }
}
