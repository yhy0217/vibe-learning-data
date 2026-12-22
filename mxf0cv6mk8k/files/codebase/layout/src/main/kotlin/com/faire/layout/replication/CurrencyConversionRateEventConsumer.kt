package com.faire.layout.replication

import com.faire.core.event.ImmutableReplicatedEntityEventConsumer
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbCurrencyConversionRate
import com.faire.layout.persistence.DbCurrencyConversionRateTable
import com.faire.money.ConversionRateCacheInvalidator
import com.faire.money.CurrencyConversionRateEvent
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.LAYOUT_SERVICE)

@Singleton
@TagProductArea(ProductArea.SEARCH)
internal class CurrencyConversionRateEventConsumer @Inject constructor(
    private val conversionRateCacheInvalidator: ConversionRateCacheInvalidator,
) : ImmutableReplicatedEntityEventConsumer<DbCurrencyConversionRate, CurrencyConversionRateEvent>(logger) {
    override fun getEntityOrNull(
        session: ReadSession,
        event: CurrencyConversionRateEvent,
    ): DbCurrencyConversionRate? {
        return session.createYawnCriteria(DbCurrencyConversionRateTable) { conversion ->
            addEq(conversion.cid.fromCurrency, event.fromCurrency)
            addEq(conversion.cid.toCurrency, event.toCurrency)
            addEq(conversion.cid.effectiveAt, event.effectiveAt)
        }.uniqueResult()
    }

    override fun consume(event: CurrencyConversionRateEvent) {
        super.consume(event)
        conversionRateCacheInvalidator.invalidateCachedRates(event.fromCurrency, event.toCurrency)
    }
}
