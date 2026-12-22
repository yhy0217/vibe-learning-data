package com.faire.catalogs.pricing_parity.mispricing.service
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.runIfNotNull
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product.LifecycleState
import org.joda.money.CurrencyUnit

internal object MispricingSeedOptionQueries {
    /**
     * The brand's published options with a non-deleted option price in [shopCurrency] that has a
     * retail price, ordered by token, capped at [maxResults] when given.
     */
    fun findSeedableOptionTokens(
        session: ReadSession,
        brandToken: Token<BRAND>,
        shopCurrency: CurrencyUnit,
        maxResults: Int?,
    ): List<Token<PRODUCT_OPTION>> = session.createYawnProjectedCriteria(DbCatalogProductOptionTable) { option ->
        val prices = join(option.pricesIncludingDeleted)
        addEq(option.brandToken, brandToken)
        addEq(option.states.lifecycleState, LifecycleState.PUBLISHED)
        addEq(prices.deleted, false)
        addEq(prices.currency, shopCurrency)
        addIsNotNull(prices.retailPriceCents)
        orderAsc(option.token)
        project(option.token)
    }.distinct().runIfNotNull(maxResults) { maxResults(it) }.list()
}
