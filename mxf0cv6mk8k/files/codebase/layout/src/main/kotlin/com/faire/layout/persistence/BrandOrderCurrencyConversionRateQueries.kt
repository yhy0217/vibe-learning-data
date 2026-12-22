package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.BrandOrder
import com.faire.yawn.project.YawnProjection
import org.joda.money.CurrencyUnit

@YawnProjection
internal data class BrandOrderCurrencyConversionRateRow(
    val brandOrderToken: Token<BRAND_ORDER>,
    val event: BrandOrder.ConversionRate.Event,
    val fromCurrency: CurrencyUnit,
    val toCurrency: CurrencyUnit,
    val rate: Double,
)

internal object BrandOrderCurrencyConversionRateQueries {
    fun findByBrandOrderTokens(
        session: ReadSession,
        brandOrderTokens: Set<Token<BRAND_ORDER>>,
    ): List<BrandOrderCurrencyConversionRateRow> {
        if (brandOrderTokens.isEmpty()) return listOf()

        return brandOrderTokens.chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE).flatMap { chunk ->
            session.createYawnProjectedCriteria(DbBrandOrderCurrencyConversionRateTable) { rates ->
                addIn(rates.cid.brandOrderToken, chunk)
                project(
                    BrandOrderCurrencyConversionRateRowProjection.create(
                        brandOrderToken = rates.cid.brandOrderToken,
                        event = rates.cid.event,
                        fromCurrency = rates.fromCurrency,
                        toCurrency = rates.toCurrency,
                        rate = rates.rate,
                    ),
                )
            }.list()
        }
    }
}
