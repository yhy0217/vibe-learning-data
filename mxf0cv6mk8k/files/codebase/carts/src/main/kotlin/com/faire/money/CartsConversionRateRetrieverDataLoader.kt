package com.faire.money

import com.faire.carts.persistence.CartsCurrencyConversionRateQueries
import com.faire.money.ConversionRateLoader.ConversionRateRetrieverDataLoader
import com.faire.money.ConversionRateLoader.ConversionRateRetrieverDataLoader.ConversionRateSavedAtTime
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

@Singleton
internal class CartsConversionRateRetrieverDataLoader @Inject constructor(
    private val transactor: Transactor,
) : ConversionRateRetrieverDataLoader {
    override fun getSavedRateAtTime(
        fromCurrency: CurrencyUnit,
        toCurrency: CurrencyUnit,
        effectiveTime: DateTime?,
    ): ConversionRateSavedAtTime? {
        return transactor.callPrimaryReadOnly { session ->
            val dbConversionRate = CartsCurrencyConversionRateQueries.getSavedRateAtTime(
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
