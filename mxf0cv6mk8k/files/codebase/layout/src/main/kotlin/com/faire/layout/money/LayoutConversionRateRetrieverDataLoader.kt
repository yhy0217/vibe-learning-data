package com.faire.layout.money

import com.faire.layout.persistence.LayoutCurrencyConversionRateQueries
import com.faire.money.ConversionRateLoader.ConversionRateRetrieverDataLoader
import com.faire.money.ConversionRateLoader.ConversionRateRetrieverDataLoader.ConversionRateSavedAtTime
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

internal class LayoutConversionRateRetrieverDataLoader @Inject constructor(
    private val transactor: Transactor,
) : ConversionRateRetrieverDataLoader {
    override fun getSavedRateAtTime(
        fromCurrency: CurrencyUnit,
        toCurrency: CurrencyUnit,
        effectiveTime: DateTime?,
    ): ConversionRateSavedAtTime? {
        return transactor.callPrimaryReadOnly { session ->
            val dbConversionRate = LayoutCurrencyConversionRateQueries.getSavedRateAtTime(
                session = session,
                fromCurrency = fromCurrency,
                toCurrency = toCurrency,
                effectiveTime = effectiveTime,
            ) ?: return@callPrimaryReadOnly null

            ConversionRateSavedAtTime(
                rate = dbConversionRate.rate,
                effectiveAt = dbConversionRate.cid.effectiveAt,
            )
        }
    }
}
