package com.faire.carts.persistence

import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

internal object CartsCurrencyConversionRateQueries {
    fun getSavedRateAtTime(
        session: ReadSession,
        fromCurrency: CurrencyUnit,
        toCurrency: CurrencyUnit,
        effectiveTime: DateTime?,
    ): DbCartsCurrencyConversionRate? {
        return session.createYawnCriteria(DbCartsCurrencyConversionRateTable) { rates ->
            addEq(rates.fromCurrency, fromCurrency)
            addEq(rates.toCurrency, toCurrency)
            if (effectiveTime != null) {
                addLe(rates.effectiveAt, effectiveTime)
            }
        }.maxBy { effectiveAt }
        // we have to use max by due to daylight savings, where we lock in a rate at 11am UTC and 10am UTC the day after
    }
}
