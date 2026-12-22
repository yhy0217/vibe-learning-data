package com.faire.recommendations.product.filter_applier

import com.faire.brand.restrictions.BrandRestrictions
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.runIfNotNull
import com.faire.common.toToken
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.restrictions.fromLayoutBrand
import com.faire.layout.restrictions.fromRetailer
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.recommenders.product.filter_applier.BrandRestrictionProductFilterApplier
import jakarta.inject.Inject
import jakarta.inject.Singleton

class RealBrandRestrictionProductFilterApplier(
    private val brandRestrictions: BrandRestrictions,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val retailer: RecommenderRetailer,
    private val maxProductsFromSameBrand: Int?,
) : BrandRestrictionProductFilterApplier {
    override fun filter(rawEntities: List<Token<PRODUCT>>): List<Token<PRODUCT>> {
        val products = layoutEntitiesProvider.getLayoutProductsByToken(rawEntities).values
        val layoutRetailer = layoutEntitiesProvider.getLayoutRetailer(retailer.token)
            ?: return rawEntities
        val brandRestrictionsRetailer = BrandRestrictions.BrandRestrictionsRetailer.fromRetailer(layoutRetailer)
        val productsGroupedByBrands = products.groupBy { it.brandToken!! }
        val brandTokens = productsGroupedByBrands.keys.map { it.toToken<BRAND>() }
        val brands = layoutEntitiesProvider.getLayoutBrandsByToken(brandTokens)
        return productsGroupedByBrands
            .filterKeys { brandTokenStr ->
                val brand = brands[brandTokenStr.toToken<BRAND>()]
                brand != null && !brandRestrictions.isBrandForbidden(
                    brand = BrandRestrictions.BrandRestrictionsBrand.fromLayoutBrand(brand),
                    retailer = brandRestrictionsRetailer,
                )
            }
            .runIfNotNull(maxProductsFromSameBrand) { max ->
                mapValues { it.value.take(max) }
            }
            .values
            .flatten()
            .map { it.token!!.toToken() }
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val brandRestrictions: BrandRestrictions,
        private val layoutEntitiesProvider: LayoutEntitiesProvider,
    ) : BrandRestrictionProductFilterApplier.Factory {
        override fun create(
            audience: RecommenderRetailer,
            data: BrandRestrictionProductFilterApplier.BrandRestrictionProductFilterApplierData,
        ): BrandRestrictionProductFilterApplier {
            return RealBrandRestrictionProductFilterApplier(
                brandRestrictions,
                layoutEntitiesProvider,
                audience,
                data.maxProductsFromSameBrand,
            )
        }
    }
}
