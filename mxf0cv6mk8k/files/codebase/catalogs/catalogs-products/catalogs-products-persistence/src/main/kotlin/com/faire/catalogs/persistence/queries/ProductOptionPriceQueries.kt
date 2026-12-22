package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.entities.DbCatalogProductOptionPrice
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionPriceTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.product.PriceRegion
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import org.joda.money.CurrencyUnit

private const val PRODUCT_OPTION_TOKEN_CHUNK_SIZE = 500

object ProductOptionPriceQueries :
    EntityQueries<DbCatalogProductOptionPrice>(DbCatalogProductOptionPrice::class.java) {
    fun findRetailPricesByProductOptionTokens(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
        currency: CurrencyUnit,
    ): Map<Token<PRODUCT_OPTION>, FaireMoney?> {
        if (productOptionTokens.isEmpty()) return mapOf()

        return session.createYawnProjectedCriteria(DbCatalogProductOptionPriceTable) { prices ->
            val productOption = join(prices.productOption)
            addIn(productOption.token, productOptionTokens)
            addEq(prices.currency, currency)
            addEq(prices.deleted, false)
            project(YawnProjections.pair(productOption.token, prices.retailPriceCents))
        }.list()
            .groupBy { it.first }
            .mapValues { (_, list) ->
                list.firstOrNull()?.second?.let { amountCents ->
                    FaireMoney(amountCents = amountCents, currency = currency.code)
                }
            }
    }

    /**
     * Returns active retail price rows for the requested options in the requested currencies.
     *
     * Returns an empty list without issuing SQL when either input is empty.
     */
    fun findRetailPricesByOptionTokensAndCurrencies(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
        currencies: Set<CurrencyUnit>,
    ): List<OptionRetailPrice> {
        if (productOptionTokens.isEmpty() || currencies.isEmpty()) return listOf()
        return session.createYawnProjectedCriteria(DbCatalogProductOptionPriceTable) { prices ->
            addEq(prices.deleted, false)
            addIn(prices.currency, currencies)
            val productOptions = join(prices.productOption)
            addIn(productOptions.token, productOptionTokens)
            project(
                ProductOptionPriceQueries_OptionRetailPriceProjection.create(
                    productOptionToken = productOptions.token,
                    currency = prices.currency,
                    priceRegion = prices.priceRegion,
                    retailPriceCents = prices.retailPriceCents,
                ),
            )
        }.list()
    }

    /**
     * Returns the non-deleted retail prices of each product option, oldest price first, loaded in a
     * few chunked queries. Options with no prices are left out of the map.
     */
    fun findActiveRetailPricesByOptionTokens(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, List<OptionRetailPrice>> {
        return productOptionTokens.toSet().chunked(maxNumberOfElementsPerInClause()).flatMap { chunk ->
            session.createYawnProjectedCriteria(DbCatalogProductOptionPriceTable) { prices ->
                addEq(prices.deleted, false)
                val productOptions = join(prices.productOption)
                addIn(productOptions.token, chunk)
                orderAsc(prices.id)
                project(
                    ProductOptionPriceQueries_OptionRetailPriceProjection.create(
                        productOptionToken = productOptions.token,
                        currency = prices.currency,
                        priceRegion = prices.priceRegion,
                        retailPriceCents = prices.retailPriceCents,
                    ),
                )
            }.list()
        }.groupBy { it.productOptionToken }
    }

    fun findActivePricesByProductOptionTokensAndPriceRegion(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
        priceRegion: PriceRegion,
    ): List<OptionRegionPrice> {
        return productOptionTokens.chunked(PRODUCT_OPTION_TOKEN_CHUNK_SIZE).flatMap { productOptionTokensChunk ->
            session.createYawnProjectedCriteria(DbCatalogProductOptionPriceTable) { prices ->
                addEq(prices.deleted, false)
                addEq(prices.priceRegion, priceRegion)
                val productOptions = join(prices.productOption)
                addIn(productOptions.token, productOptionTokensChunk)
                addNotEq(productOptions.states.lifecycleState, SOFT_DELETED)
                project(
                    ProductOptionPriceQueries_OptionRegionPriceProjection.create(
                        productToken = productOptions.productToken,
                        productOptionToken = productOptions.token,
                        currency = prices.currency,
                        wholesalePriceCents = prices.wholesalePriceCents,
                        retailPriceCents = prices.retailPriceCents,
                    ),
                )
            }.list()
        }
    }

    @YawnProjection
    data class OptionRegionPrice(
        val productToken: Token<PRODUCT>,
        val productOptionToken: Token<PRODUCT_OPTION>,
        val currency: CurrencyUnit?,
        val wholesalePriceCents: Long?,
        val retailPriceCents: Long?,
    )

    @YawnProjection
    data class OptionRetailPrice(
        val productOptionToken: Token<PRODUCT_OPTION>,
        val currency: CurrencyUnit?,
        val priceRegion: PriceRegion?,
        val retailPriceCents: Long?,
    ) {
        fun toFaireMoney(): FaireMoney? {
            val currency = currency ?: return null
            val retailPriceCents = retailPriceCents ?: return null
            return FaireMoney(amountCents = retailPriceCents, currency = currency.code)
        }
    }
}
