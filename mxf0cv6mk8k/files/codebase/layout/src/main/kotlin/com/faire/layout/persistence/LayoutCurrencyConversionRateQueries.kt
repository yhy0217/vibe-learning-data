package com.faire.layout.persistence

import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

internal object LayoutCurrencyConversionRateQueries {
    fun getSavedRateAtTime(
        session: ReadSession,
        fromCurrency: CurrencyUnit,
        toCurrency: CurrencyUnit,
        effectiveTime: DateTime?,
    ): DbCurrencyConversionRate? {
        return session.createYawnCriteria(DbCurrencyConversionRateTable) { conversion ->
            addEq(conversion.cid.fromCurrency, fromCurrency)
            addEq(conversion.cid.toCurrency, toCurrency)
            if (effectiveTime != null) {
                addLe(conversion.cid.effectiveAt, effectiveTime)
            }
        } // we have to use max by due to daylight savings, where we lock in a rate at 11am UTC and 10am UTC the day after
            .maxBy { cid.effectiveAt }
    }
}
