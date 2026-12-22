package com.faire.layout.recommendations.product.filter_applier

import com.faire.address.Continent
import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.filterNotNullKeys
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.session.UserSessionLocation
import com.faire.layout.persistence.DbBrand.Companion.getBrandsByTokens
import com.faire.layout.persistence.DbProduct.Companion.getProductsByTokens
import com.faire.proto.layout.LayoutBrand
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.recommenders.product.filter_applier.RetailerLocationProductFilterApplier
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

class LayoutRetailerLocationProductFilterApplier(
    private val wireCache: WireCache,
    private val retailer: RecommenderRetailer?,
    private val minProducts: Int,
    private val userSessionLocationProvider: ActionScoped<UserSessionLocation>,
) : RetailerLocationProductFilterApplier {
    override fun filter(
        rawEntities: List<Token<PRODUCT>>,
    ): List<Token<PRODUCT>> {
        val retailerCountry = retailer?.country ?: userSessionLocationProvider.getIfInScope()?.country
        val products = wireCache.getProductsByTokens(rawEntities).values
        val brands = wireCache.getBrandsByTokens(products.mapNotNull { it.brandToken?.toToken<BRAND>() })
        val productsGroupedByCountry = products
            .groupBy { product ->
                val brand = product.brandToken?.let { brands[it.toToken<BRAND>()] }
                Country.fromIsoCode(brand?.getBestCountry())
            }
            .filterNotNullKeys()

        val retailerContinent = retailerCountry?.let { Continent.getContinentFromCountry(retailerCountry) }

        // 1. products within retailer's country
        val productsInRetailerCountry = productsGroupedByCountry[retailerCountry] ?: listOf()
        if (productsInRetailerCountry.size >= minProducts) {
            return productsInRetailerCountry.map { it.token!!.toToken() }
        }

        // 2. products within the retailer's continent
        val retailerContinentCountries = retailerContinent?.countries?.toList() ?: listOf()
        val productsInRetailerContinent = productsGroupedByCountry
            .filterKeys { country -> country in retailerContinentCountries }
            .values
            .flatten()
        if (productsInRetailerContinent.size >= minProducts) {
            return productsInRetailerContinent.map { it.token!!.toToken() }
        }

        // 3. Fill in the rest with NAM products
        val namCountries = listOf(Country.USA, Country.CAN)
        if (retailerCountry in namCountries) return productsInRetailerContinent.map { it.token!!.toToken() }
        val namProducts = productsGroupedByCountry
            .filterKeys { country -> country in namCountries }
            .values
            .flatten()
        return (productsInRetailerContinent + namProducts).map { it.token!!.toToken() }
    }

    private fun LayoutBrand.getBestCountry(): String? = shipsFromCountry ?: basedInCountry

    @Singleton
    class Factory @Inject internal constructor(
        private val wireCache: WireCache,
        private val userSessionLocationProvider: ActionScoped<UserSessionLocation>,
    ) : RetailerLocationProductFilterApplier.Factory {
        override fun create(
            audience: RecommenderRetailer?,
            data: RetailerLocationProductFilterApplier.RetailerLocationProductFilterApplierData,
        ): RetailerLocationProductFilterApplier {
            return LayoutRetailerLocationProductFilterApplier(
                wireCache,
                audience,
                data.minProducts,
                userSessionLocationProvider,
            )
        }
    }
}
