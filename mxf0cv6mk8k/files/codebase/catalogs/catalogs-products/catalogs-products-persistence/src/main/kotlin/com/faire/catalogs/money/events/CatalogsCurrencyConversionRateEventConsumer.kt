package com.faire.catalogs.money.events

import com.faire.catalogs.persistence.replicated.entities.DbCatalogCurrencyConversionRate
import com.faire.catalogs.persistence.replicated.entities.DbCatalogCurrencyConversionRateTable
import com.faire.core.event.ImmutableReplicatedEntityEventConsumer
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.money.ConversionRateCacheInvalidator
import com.faire.money.CurrencyConversionRateEvent
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CURRENCY_CONVERSION)

@Singleton
@TagProductArea(ProductArea.CURRENCY_CONVERSION)
internal class CatalogsCurrencyConversionRateEventConsumer @Inject constructor(
    private val conversionRateCacheInvalidator: ConversionRateCacheInvalidator,
) : ImmutableReplicatedEntityEventConsumer<DbCatalogCurrencyConversionRate, CurrencyConversionRateEvent>(logger) {
    override fun getEntityOrNull(
        session: ReadSession,
        event: CurrencyConversionRateEvent,
    ): DbCatalogCurrencyConversionRate? {
        return session.createYawnCriteria(DbCatalogCurrencyConversionRateTable) { rate ->
            addEq(rate.fromCurrency, event.fromCurrency)
            addEq(rate.toCurrency, event.toCurrency)
            addEq(rate.effectiveAt, event.effectiveAt)
        }.uniqueResult()
    }

    override fun consume(event: CurrencyConversionRateEvent) {
        super.consume(event)
        conversionRateCacheInvalidator.invalidateCachedRates(event.fromCurrency, event.toCurrency)
    }
}
