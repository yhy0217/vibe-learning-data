package com.faire.layout.brand_page

import com.faire.category.TaxonomyTypeCategoryFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.inference.features.NonFeatureTypes
import com.faire.inference.features.StreamingFeatureStore
import com.faire.layout.persistence.DbProduct.Companion.getProduct
import com.faire.recommendations.BrandSimilarity
import com.faire.recommendations.RecommenderRetailer
import com.faire.search.RetrieveSimilarBrandsFromKNNClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutBrandSimilarityDataLoader @Inject constructor(
    private val retrieveSimilarBrandsFromKNNClient: RetrieveSimilarBrandsFromKNNClient,
    private val streamingFeatureStore: StreamingFeatureStore,
    private val taxonomyTypeCategoryFetcher: TaxonomyTypeCategoryFetcher,
    private val wireCache: WireCache,
) : BrandSimilarity.DataLoader {

    override fun getC2CategoriesForBrand(
        brandToken: Token<BRAND>,
        retailerToken: Token<RETAILER>,
    ): List<String> {
        val listClickedProductToken = streamingFeatureStore.getNonFeature(
            nonFeatureType = NonFeatureTypes.ClickedProducts,
            identifier = retailerToken.id,
        )?.clickedProducts
            ?.firstOrNull()
            ?.product
            ?.productToken

        val lastClickedProduct = listClickedProductToken?.let { wireCache.getProduct(it) }
        // sometimes there might be delay in the streaming data, so we'll only use last clicked product's C2s if the
        // product is from the source brand
        return if (lastClickedProduct == null || lastClickedProduct.brandToken != brandToken.id) {
            listOf()
        } else {
            lastClickedProduct.taxonomyTypeToken?.let { taxonomyTypeTokenString ->
                val taxonomyTypeToken = taxonomyTypeTokenString.toToken<TAXONOMY_TYPE>()
                taxonomyTypeCategoryFetcher.getC2PathIdentifiersForTaxonomyTypeTokens(
                    listOf(taxonomyTypeToken),
                )[taxonomyTypeToken]
            } ?: listOf()
        }
    }

    override fun retrieveSimilarBrandsUsingKNN(
        brandToken: Token<BRAND>,
        retailer: RecommenderRetailer,
        requestId: String,
        sourceName: String,
        useMultiTowerV2: Boolean,
        c2Categories: List<String>,
        useNewBrandSources: Boolean,
    ): List<Token<BRAND>> {
        return retrieveSimilarBrandsFromKNNClient.retrieveAndFilterSimilarBrandsUsingKNN(
            brandToken = brandToken,
            retailerToken = retailer.token,
            retailerCountry = retailer.country,
            retailerLastOrderAt = retailer.lastOrderAt?.millis,
            requestId = requestId,
            sourceName = sourceName,
            useMultiTowerV2 = useMultiTowerV2,
            c2Categories = c2Categories,
            useNewBrandSources = useNewBrandSources,
        )
    }
}
