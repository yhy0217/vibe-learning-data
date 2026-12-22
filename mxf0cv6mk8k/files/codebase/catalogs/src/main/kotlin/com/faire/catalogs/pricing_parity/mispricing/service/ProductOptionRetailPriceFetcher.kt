package com.faire.catalogs.pricing_parity.mispricing.service
import com.faire.address.toPriceRegion
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.queries.ProductOptionPriceQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.ReadSession
import com.faire.product.GeoSpecificPricing
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Resolves each requested option's Faire-side retail price in the brand's `shopCurrency`.
 * Options without an active retail price in that currency are absent from the result.
 */
@Singleton
internal class ProductOptionRetailPriceFetcher @Inject internal constructor(
    private val geoSpecificPricing: GeoSpecificPricing,
) {
    fun findRetailPricesInBrandShopCurrencyByOptionTokens(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, FaireMoney> {
        if (productOptionTokens.isEmpty()) return mapOf()

        val brandTokenByOptionToken =
            ProductOptionQueries.findBrandTokensByOptionTokens(session, productOptionTokens)
        if (brandTokenByOptionToken.isEmpty()) return mapOf()

        val shopCurrencyByBrandToken =
            BrandQueries.findShopCurrenciesByBrandTokens(session, brandTokenByOptionToken.values.toSet())
        if (shopCurrencyByBrandToken.isEmpty()) return mapOf()

        val dominantPriceRegionByCurrency = shopCurrencyByBrandToken.values.toSet().associateWith { currency ->
            geoSpecificPricing.getDominantPriceGeoConstraintForCurrencyUnitOrThrow(currency).toPriceRegion()
        }

        val retailPriceByOptionTokenAndCurrency = ProductOptionPriceQueries
            .findRetailPricesByOptionTokensAndCurrencies(
                session = session,
                productOptionTokens = brandTokenByOptionToken.keys,
                currencies = shopCurrencyByBrandToken.values.toSet(),
            )
            .mapNotNull { row ->
                val currency = row.currency ?: return@mapNotNull null
                if (currency !in dominantPriceRegionByCurrency) return@mapNotNull null
                row.takeIf { it.toFaireMoney() != null }
            }
            .groupBy { it.productOptionToken to checkNotNull(it.currency) }
            .mapValues { (_, rows) ->
                // Regional overrides can share a currency; prefer the base region when present.
                val dominantPriceRegion = dominantPriceRegionByCurrency.getValue(checkNotNull(rows.first().currency))
                checkNotNull(
                    (rows.firstOrNull { it.priceRegion == dominantPriceRegion } ?: rows.first()).toFaireMoney(),
                )
            }

        return brandTokenByOptionToken.entries.mapNotNull { (optionToken, brandToken) ->
            val currency = shopCurrencyByBrandToken[brandToken] ?: return@mapNotNull null
            val price = retailPriceByOptionTokenAndCurrency[optionToken to currency] ?: return@mapNotNull null
            optionToken to price
        }.toMap()
    }
}
