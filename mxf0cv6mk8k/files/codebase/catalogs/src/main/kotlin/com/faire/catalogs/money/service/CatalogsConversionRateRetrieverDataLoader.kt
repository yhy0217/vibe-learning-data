@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.money.service

import com.faire.catalogs.persistence.queries.CatalogsCurrencyConversionRateQueries
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.money.ConversionRateLoader.ConversionRateRetrieverDataLoader
import com.faire.money.ConversionRateLoader.ConversionRateRetrieverDataLoader.ConversionRateSavedAtTime
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

@Singleton
internal class CatalogsConversionRateRetrieverDataLoader @Inject constructor(
    private val transactor: Transactor,
) : ConversionRateRetrieverDataLoader {
    override fun getSavedRateAtTime(
        fromCurrency: CurrencyUnit,
        toCurrency: CurrencyUnit,
        effectiveTime: DateTime?,
    ): ConversionRateSavedAtTime? {
        return transactor.callPrimaryReadOnly { session ->
            val dbConversionRate = CatalogsCurrencyConversionRateQueries.getSavedRateAtTime(
                session = session,
                fromCurrency = fromCurrency,
                toCurrency = toCurrency,
                effectiveTime = effectiveTime,
            ) ?: return@callPrimaryReadOnly null

            ConversionRateSavedAtTime(
                rate = dbConversionRate.rate,
                effectiveAt = dbConversionRate.effectiveAt,
            )
        }
    }
}
