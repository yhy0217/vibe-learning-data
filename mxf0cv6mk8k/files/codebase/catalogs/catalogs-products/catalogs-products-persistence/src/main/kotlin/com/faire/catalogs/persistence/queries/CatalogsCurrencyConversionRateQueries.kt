@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.replicated.entities.DbCatalogCurrencyConversionRate
import com.faire.catalogs.persistence.replicated.entities.DbCatalogCurrencyConversionRateTable
import com.faire.common.applyIfNotNull
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

object CatalogsCurrencyConversionRateQueries {
    fun getSavedRateAtTime(
        session: ReadSession,
        fromCurrency: CurrencyUnit,
        toCurrency: CurrencyUnit,
        effectiveTime: DateTime?,
    ): DbCatalogCurrencyConversionRate? {
        return session.createYawnCriteria(DbCatalogCurrencyConversionRateTable) { rate ->
            addEq(rate.fromCurrency, fromCurrency)
            addEq(rate.toCurrency, toCurrency)
            applyIfNotNull(effectiveTime) {
                addLe(rate.effectiveAt, it)
            }
        }
            // we have to use max by due to daylight savings, where we lock in a rate at 11am UTC
            // and 10am UTC the day after
            .maxBy { effectiveAt }
    }
}
