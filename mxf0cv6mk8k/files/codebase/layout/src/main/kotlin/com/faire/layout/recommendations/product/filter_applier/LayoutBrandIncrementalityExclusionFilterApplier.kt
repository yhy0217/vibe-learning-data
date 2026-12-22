package com.faire.layout.recommendations.product.filter_applier

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.time.Clock
import com.faire.layout.persistence.DbBrand.Companion.getBrandsByTokens
import com.faire.layout.persistence.DbProduct.Companion.getProductsByTokens
import com.faire.proto.data.LayoutProduct
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.recommenders.product.filter_applier.BrandIncrementalityExclusionFilterApplier
import com.faire.search.brands.createRulesForRetailer
import com.faire.search.brands.incrementality.BrandIncrementalityExclusionRule
import com.faire.search.brands.logging.BrandExclusionRuleHiddenResultLog
import com.faire.search.brands.logging.BrandExclusionRulesHiddenResultsLogger
import com.faire.search.brands.removeExcludedLayoutBrandsAndReturnExclusions
import jakarta.inject.Inject
import jakarta.inject.Singleton

class LayoutBrandIncrementalityExclusionFilterApplier(
    private val wireCache: WireCache,
    private val brandIncrementalityExclusionRuleFactory: BrandIncrementalityExclusionRule.Factory,
    private val brandsExclusionsLogger: BrandExclusionRulesHiddenResultsLogger,
    private val clock: Clock,
    private val retailer: RecommenderRetailer,
    private val requestId: String,
    private val maxNumSimilarProducts: Int,
) : BrandIncrementalityExclusionFilterApplier {
    override fun filter(
        rawEntities: List<Token<PRODUCT>>,
    ): List<Token<PRODUCT>> {
        if (requestId == "") return rawEntities

        val retailerToken = retailer.token
        val products = wireCache.getProductsByTokens(rawEntities).values
        val excludedBrandTokens = getBrandTokensToExclude(retailerToken, products)
        val (excludedProducts, nonExcludedProducts) = products.partition {
            it.brandToken?.toToken<BRAND>() in excludedBrandTokens
        }

        logExcludedSimilarBrands(
            rankedProducts = rawEntities,
            excludedProducts = excludedProducts,
            retailerToken = retailerToken,
            requestId = requestId,
            maxNumSimilarProducts = maxNumSimilarProducts,
        )

        return nonExcludedProducts.map { it.token!!.toToken() }
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val wireCache: WireCache,
        private val brandIncrementalityExclusionRuleFactory: BrandIncrementalityExclusionRule.Factory,
        private val brandsExclusionsLogger: BrandExclusionRulesHiddenResultsLogger,
        private val clock: Clock,
    ) : BrandIncrementalityExclusionFilterApplier.Factory {
        override fun create(
            audience: RecommenderRetailer,
            data: BrandIncrementalityExclusionFilterApplier.BrandIncrementalityExclusionFilterApplierData,
        ): BrandIncrementalityExclusionFilterApplier {
            return LayoutBrandIncrementalityExclusionFilterApplier(
                wireCache = wireCache,
                brandIncrementalityExclusionRuleFactory = brandIncrementalityExclusionRuleFactory,
                brandsExclusionsLogger = brandsExclusionsLogger,
                clock = clock,
                retailer = audience,
                requestId = data.requestId,
                maxNumSimilarProducts = data.maxNumSimilarProducts,
            )
        }
    }

    private fun getBrandTokensToExclude(
        retailerToken: Token<RETAILER>,
        products: Collection<LayoutProduct>,
    ): Set<Token<BRAND>> {
        val brandTokens = products.mapNotNull { it.brandToken?.toToken<BRAND>() }
        val brands = wireCache.getBrandsByTokens(brandTokens).values

        val (_, excludedBrands) = setOf(brandIncrementalityExclusionRuleFactory)
            .createRulesForRetailer(retailerToken)
            .removeExcludedLayoutBrandsAndReturnExclusions(brands)

        return excludedBrands.mapToSet { it.brandToken }
    }

    private fun logExcludedSimilarBrands(
        rankedProducts: List<Token<PRODUCT>>,
        excludedProducts: List<LayoutProduct>,
        retailerToken: Token<RETAILER>,
        requestId: String,
        maxNumSimilarProducts: Int,
    ) {
        val positionsIfNotExcluded = rankedProducts.mapIndexed { index, result -> result to index }.toMap()

        for (product in excludedProducts) {
            val originalPosition = positionsIfNotExcluded.getValue(product.token!!.toToken())

            if (originalPosition >= maxNumSimilarProducts) {
                // If the original position exceeds the maximum number of products displayed,
                // hiding such a product will not have any effect
                continue
            }

            brandsExclusionsLogger.addRecord(
                BrandExclusionRuleHiddenResultLog(
                    exclusionRuleName = BrandIncrementalityExclusionRule.getRuleName(),
                    retailerToken = retailerToken.id,
                    requestId = requestId,
                    candidateToken = product.token!!,
                    position = originalPosition + 1,
                    pageNumber = null,
                    pagePosition = null,
                    containerName = null,
                    createdAt = clock.currentInstant(),
                    originatingRequestId = null,
                ),
            )
        }
    }
}
