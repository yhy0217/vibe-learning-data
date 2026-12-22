package com.faire.layout.product_page

import com.faire.address.Country
import com.faire.address.isInCountryGroup
import com.faire.category.CategoryTree
import com.faire.category.TaxonomyTypeCategoryNameFetcher
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.runIf
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.http.safeExecute
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbProduct.Companion.getProductsByTokens
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.product.ProductRecommendationHelper
import com.faire.product.metrics.SimilarProductsFromOtherBrandsLabelScope
import com.faire.product.metrics.SimilarProductsFromOtherBrandsMetric
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.Product
import com.faire.proto.data.SearchServiceClient
import com.faire.proto.data.SearchSimilarProductsFromOtherBrandRpcRequest
import com.faire.proto.data.SearchSimilarProductsFromOtherBrandRpcResponse
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.fromLayoutRetailer
import com.faire.recommendations.product.GenericProductTokenRecommender
import com.faire.recommendations.recommenders.product.filter_applier.BrandIncrementalityExclusionFilterApplier
import com.faire.recommendations.recommenders.product.filter_applier.BrandRestrictionProductFilterApplier
import com.faire.recommendations.recommenders.product.filter_applier.IneligiblePreorderProductFilterApplier
import com.faire.recommendations.recommenders.product.filter_applier.LowQualityProductFilterApplier
import com.faire.recommendations.recommenders.product.filter_applier.OffensiveProductFilterApplier
import com.faire.recommendations.recommenders.product.filter_applier.ProductFromOtherBrandFilterApplier
import com.faire.recommendations.recommenders.product.filter_applier.RetailerLocationProductFilterApplier
import com.faire.recommendations.recommenders.product.filter_applier.RetailerRestrictionsProductFilterApplier
import com.faire.recommendations.recommenders.product.filter_applier.SameC3CategoryProductFilterApplier
import com.faire.recommendations.recommenders.product.filter_applier.ZipCodeProtectionProductFilterApplier
import com.faire.recommendations.recommenders.product.mapper_applier.SimilarProductWithMultimodalImageKNNMapperApplier
import com.faire.recommendations.recommenders.product.ranker_applier.InferenceProductRankerApplier
import com.faire.retailers.pre_signup_activities.RetailerPreSignUpActivity
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class LayoutProductRecommendationHelper @Inject constructor(
    private val productSuggestions: LayoutProductSuggestions,
    private val wireCache: WireCache,
    private val genericProductTokenRecommenderFactory: GenericProductTokenRecommender.Factory,
    private val similarProductWithMultimodalImageKNNMapperApplierFactory:
    SimilarProductWithMultimodalImageKNNMapperApplier.Factory,
    private val productFromOtherBrandFilterApplierFactory: ProductFromOtherBrandFilterApplier.Factory,
    private val lowQualityProductFilterApplierFactory: LowQualityProductFilterApplier.Factory,
    private val sameC3CategoryProductFilterApplierFactoryProvider:
    Provider<SameC3CategoryProductFilterApplier.Factory>,
    private val ineligiblePreorderProductFilterApplierFactory: IneligiblePreorderProductFilterApplier.Factory,
    private val brandRestrictionProductFilterApplierFactory: BrandRestrictionProductFilterApplier.Factory,
    private val zipCodeProtectionProductFilterApplierFactory: ZipCodeProtectionProductFilterApplier.Factory,
    private val retailerRestrictionsProductFilterApplierFactory: RetailerRestrictionsProductFilterApplier.Factory,
    private val offensiveProductFilterApplierFactory: OffensiveProductFilterApplier.Factory,
    private val retailerLocationProductFilterApplierFactory: RetailerLocationProductFilterApplier.Factory,
    private val brandIncrementalityExclusionFilterApplierFactory: BrandIncrementalityExclusionFilterApplier.Factory,
    private val searchServiceClient: SearchServiceClient,
    private val inferenceProductRankerApplierFactory: InferenceProductRankerApplier.Factory,
    private val taxonomyTypeCategoryNameFetcher: TaxonomyTypeCategoryNameFetcher,
) : ProductRecommendationHelper {
    override fun getSimilarProducts(
        productToken: Token<PRODUCT>,
        country: Country,
    ): List<Token<PRODUCT>> {
        TODO("Not yet implemented")
    }

    override fun getRecentlyViewedProductsAndBrands(
        retailerToken: Token<RETAILER>,
        sourceProductToken: Token<PRODUCT>?,
        excludedProduct: ProductRecommendationHelper.ProductAndBrandToken?,
        numResults: Long,
        sourceName: String,
        requestId: String?,
    ): ProductRecommendationHelper.ProductsAndBrands {
        return productSuggestions.recentlyViewedProductsAndBrands(
            retailerToken = retailerToken,
            excludedProductToken = excludedProduct?.productToken,
            excludedProductBrandToken = excludedProduct?.brandToken,
            numResults = numResults,
        )
    }

    override fun getRecentlyEngagedProducts(
        retailer: RecommenderRetailer,
        lookBackDays: Int,
        maxResultsFromEachSource: Int,
        retailerPreSignUpActivity: RetailerPreSignUpActivity?,
    ): List<Token<PRODUCT>> = productSuggestions.recentlyEngagedProducts(
        retailer,
        lookBackDays,
        maxResultsFromEachSource,
        retailerPreSignUpActivity,
    )

    override fun getTaxonomyTypesAndCategoriesForProducts(
        productTokens: List<Token<PRODUCT>>,
        categoryTree: CategoryTree,
    ): Map<Token<PRODUCT>, ProductRecommendationHelper.ProductTaxonomyAndCategories> {
        val productsToTaxonomyTypes =
            wireCache.getProductsByTokens(productTokens).map { it.key to it.value.taxonomyType }
        val distinctTaxonomyTypes = productsToTaxonomyTypes.mapNotNull { it.second?.token }.distinct()
        val taxonomyTypesToCategories =
            taxonomyTypeCategoryNameFetcher.getCategoryPathIdentifiers(distinctTaxonomyTypes)
        val mappedResults = mutableMapOf<Token<PRODUCT>, ProductRecommendationHelper.ProductTaxonomyAndCategories>()
        for ((productToken, taxonomyType) in productsToTaxonomyTypes) {
            val categoryPathIdentifiers = taxonomyTypesToCategories[taxonomyType?.token]?.distinct()
            val productTaxonomyAndCategories = ProductRecommendationHelper.ProductTaxonomyAndCategories(
                productToken = productToken,
                taxonomyTypeToken = taxonomyType?.token,
                categoryPathIdentifiersByLevel = categoryPathIdentifiers.orEmpty()
                    .mapNotNull { pathId ->
                        categoryTree.findCategoryByPathIdentifier(pathId)?.treeLevel?.let { it to pathId }
                    }
                    .groupBy({ it.first }, { it.second }),
            )
            mappedResults[productToken] = productTaxonomyAndCategories
        }
        return mappedResults
    }

    override fun getSimilarProductsWithMultimodalImageKNN(
        productToken: String,
        maxNumSimilarProducts: Int,
        minNumSimilarProducts: Int,
        maxProductsFromSameBrand: Int,
        shouldFilterOffensiveProducts: Boolean,
        shouldApplyFallback: Boolean,
        maxNumResultsFromES: Int?,
        requestId: String,
        retailerToken: Token<RETAILER>,
        sourceName: String,
        shouldApplyRealTimeRanker: Boolean,
        page: SimilarProductsFromOtherBrandsLabelScope.Page,
    ): List<Product>? {
        val retailer = wireCache.getRetailer(retailerToken) ?: return null
        val recommenderRetailer = RecommenderRetailer.fromLayoutRetailer(retailer)
        val sourceProductToken = productToken.toToken<PRODUCT>()

        val recommendedProductTokens = buildKnnRecommendationPipeline(
            recommenderRetailer = recommenderRetailer,
            sourceProductToken = sourceProductToken,
            sourceName = sourceName,
            maxNumResultsFromES = maxNumResultsFromES,
            requestId = requestId,
            maxProductsFromSameBrand = maxProductsFromSameBrand,
            shouldFilterOffensiveProducts = shouldFilterOffensiveProducts,
            maxNumSimilarProducts = maxNumSimilarProducts,
        )

        val resolved = resolveWithFallback(
            recommendedProductTokens = recommendedProductTokens,
            shouldApplyFallback = shouldApplyFallback,
            maxNumSimilarProducts = maxNumSimilarProducts,
            productToken = productToken,
            retailerToken = retailerToken,
            requestId = requestId,
            sourceName = sourceName,
        )

        val overallProductTokens = (resolved.similarProductTokens + resolved.fallbackTokens)
            .distinct()
            .take(maxNumSimilarProducts)

        recordSimilarProductsMetric(
            fallbackCount = resolved.fallbackTokens.size,
            similarCount = resolved.similarProductTokens.size,
            maxNumSimilarProducts = maxNumSimilarProducts,
            overallCount = overallProductTokens.size,
            page = page,
            isEURetailer = recommenderRetailer.country.isInCountryGroup(CountryGroup.FAIRELY_EUROPEAN_REGION),
        )

        return overallProductTokens
            .takeUnless { it.size < minNumSimilarProducts }
            ?.map { Product(token = it.id) }
    }

    override fun getSimilarProductsFromSameBrandWithMultimodalImageKNNV2(
        productToken: String,
        maxNumSimilarProducts: Int,
        minNumSimilarProducts: Int,
        requestId: String,
        retailerToken: Token<RETAILER>,
        sourceName: String,
        shouldApplyRealTimeRanker: Boolean,
    ): List<Product>? {
        TODO("Not yet implemented")
    }

    override fun rankProductsInRealTime(
        productTokens: List<String>,
        retailerToken: Token<RETAILER>,
        retailer: RecommenderRetailer,
        categoryPathIdentifier: String?,
        requestId: String,
        sourceName: String,
        minProducts: Int,
        maxProducts: Int,
    ): List<String> {
        return genericProductTokenRecommenderFactory
            .create(
                retailer = retailer,
                sourceName = sourceName,
                initialEntities = productTokens.map { it.toToken() },
            )
            .rankWith(
                inferenceProductRankerApplierFactory.create(
                    audience = retailer,
                    data = InferenceProductRankerApplier.InferenceProductRankerApplierData(
                        requestId = requestId,
                        maxProductsToTake = maxProducts,
                        categoryPathIdentifier = categoryPathIdentifier,
                    ),
                ),
            )
            .takeResults(minResult = minProducts, maxResult = maxProducts)
            ?.map { it.id } ?: productTokens.take(maxProducts)
    }

    private fun buildKnnRecommendationPipeline(
        recommenderRetailer: RecommenderRetailer,
        sourceProductToken: Token<PRODUCT>,
        sourceName: String,
        maxNumResultsFromES: Int?,
        requestId: String,
        maxProductsFromSameBrand: Int,
        shouldFilterOffensiveProducts: Boolean,
        maxNumSimilarProducts: Int,
    ): List<Token<PRODUCT>> {
        return genericProductTokenRecommenderFactory
            .create(
                retailer = recommenderRetailer,
                sourceName = sourceName,
                initialEntities = listOf(sourceProductToken),
            )
            .filterWith(
                similarProductWithMultimodalImageKNNMapperApplierFactory.create(
                    recommenderRetailer,
                    SimilarProductWithMultimodalImageKNNMapperApplier
                        .SimilarProductWithMultimodalImageKNNMapperApplierData(
                            maxNumResultsFromES = maxNumResultsFromES,
                            requestId = requestId,
                            sourceName = sourceName,
                        ),
                ),
            )
            .filterWith(
                productFromOtherBrandFilterApplierFactory.create(
                    audience = Unit,
                    data = ProductFromOtherBrandFilterApplier.ProductFromOtherBrandFilterApplierData(
                        productToken = sourceProductToken,
                    ),
                ),
            )
            .filterWith(
                lowQualityProductFilterApplierFactory.create(
                    audience = recommenderRetailer,
                    data = LowQualityProductFilterApplier.LowQualityProductFilterApplierData(),
                ),
            )
            .filterWith(
                sameC3CategoryProductFilterApplierFactoryProvider.get().create(
                    audience = Unit,
                    data = SameC3CategoryProductFilterApplier.SameC3CategoryProductFilterApplierData(
                        sourceProductToken = sourceProductToken,
                    ),
                ),
            )
            .filterWith(
                ineligiblePreorderProductFilterApplierFactory.create(
                    audience = recommenderRetailer,
                    data = IneligiblePreorderProductFilterApplier.IneligiblePreorderProductFilterApplierData(),
                ),
            )
            .filterWith(
                brandRestrictionProductFilterApplierFactory.create(
                    audience = recommenderRetailer,
                    data = BrandRestrictionProductFilterApplier.BrandRestrictionProductFilterApplierData(
                        maxProductsFromSameBrand = maxProductsFromSameBrand,
                    ),
                ),
            )
            .filterWith(
                zipCodeProtectionProductFilterApplierFactory.create(
                    audience = recommenderRetailer,
                    data = ZipCodeProtectionProductFilterApplier.ZipCodeProtectionProductFilterApplierData(
                        maxProductsFromSameBrand = maxProductsFromSameBrand,
                    ),
                ),
            )
            .filterWith(
                retailerRestrictionsProductFilterApplierFactory.create(
                    audience = recommenderRetailer,
                    data = RetailerRestrictionsProductFilterApplier.RetailerRestrictionsProductFilterApplierData(),
                ),
            )
            .runIf(shouldFilterOffensiveProducts) {
                filterWith(
                    offensiveProductFilterApplierFactory.create(
                        audience = Unit,
                        data = OffensiveProductFilterApplier.OffensiveProductFilterApplierData(),
                    ),
                )
            }
            .filterWith(
                retailerLocationProductFilterApplierFactory.create(
                    audience = recommenderRetailer,
                    data = RetailerLocationProductFilterApplier.RetailerLocationProductFilterApplierData(),
                ),
            )
            .filterWith(
                brandIncrementalityExclusionFilterApplierFactory.create(
                    audience = recommenderRetailer,
                    data = BrandIncrementalityExclusionFilterApplier.BrandIncrementalityExclusionFilterApplierData(
                        requestId = requestId,
                        maxNumSimilarProducts = maxNumSimilarProducts,
                    ),
                ),
            )
            // TODO: shouldApplyRealTimeRanker is not yet honored here (no current caller passes true);
            //  port a rankWith(...) step here, matching RealProductRecommendationHelper, once one does.
            .takeResults(maxResult = maxNumSimilarProducts) ?: listOf()
    }

    private fun resolveWithFallback(
        recommendedProductTokens: List<Token<PRODUCT>>,
        shouldApplyFallback: Boolean,
        maxNumSimilarProducts: Int,
        productToken: String,
        retailerToken: Token<RETAILER>,
        requestId: String,
        sourceName: String,
    ): ResolvedSimilarProducts {
        val similarProductTokens = wireCache.getProductsByTokens(recommendedProductTokens).let { resolved ->
            recommendedProductTokens.filter { it in resolved }
        }

        val fallbackTokens = if (shouldApplyFallback && similarProductTokens.size < maxNumSimilarProducts) {
            val rawFallbackTokens = similarProductsFromOtherBrands(
                productToken = productToken,
                retailerToken = retailerToken,
                maxNumResults = maxNumSimilarProducts - similarProductTokens.size,
                requestId = requestId,
                sourceName = sourceName,
            )
            wireCache.getProductsByTokens(rawFallbackTokens).let { resolved ->
                rawFallbackTokens.filter { it in resolved }
            }
        } else {
            listOf()
        }

        return ResolvedSimilarProducts(similarProductTokens = similarProductTokens, fallbackTokens = fallbackTokens)
    }

    private data class ResolvedSimilarProducts(
        val similarProductTokens: List<Token<PRODUCT>>,
        val fallbackTokens: List<Token<PRODUCT>>,
    )

    private fun recordSimilarProductsMetric(
        fallbackCount: Int,
        similarCount: Int,
        maxNumSimilarProducts: Int,
        overallCount: Int,
        page: SimilarProductsFromOtherBrandsLabelScope.Page,
        isEURetailer: Boolean,
    ) {
        SimilarProductsFromOtherBrandsMetric.increment(
            SimilarProductsFromOtherBrandsMetric.Labels.FALLBACK_COUNT withValue fallbackCount,
            SimilarProductsFromOtherBrandsLabelScope.Labels.SIMILAR_PRODUCT_COUNT withValue similarCount,
            SimilarProductsFromOtherBrandsLabelScope.Labels.MAX_NUM_SIMILAR_PRODUCT withValue maxNumSimilarProducts,
            SimilarProductsFromOtherBrandsLabelScope.Labels.UNIQUE_COUNT withValue overallCount,
            SimilarProductsFromOtherBrandsMetric.Labels.PAGE withValue page,
            SimilarProductsFromOtherBrandsMetric.Labels.IS_EU_RETAILER withValue isEURetailer,
        )
    }

    private fun similarProductsFromOtherBrands(
        productToken: String,
        retailerToken: Token<RETAILER>,
        maxNumResults: Int,
        requestId: String,
        sourceName: String,
    ): List<Token<PRODUCT>> {
        return searchServiceClient.SearchSimilarProductsFromOtherBrand()
            .safeExecute(
                SearchSimilarProductsFromOtherBrandRpcRequest(
                    productToken = productToken,
                    retailerToken = retailerToken.id,
                    requestId = requestId,
                    maxNumResults = maxNumResults,
                    sourceName = sourceName,
                    enableFallback = true,
                ),
            ) { _, _ ->
                SearchSimilarProductsFromOtherBrandRpcResponse(productTokens = listOf())
            }
            .productTokens
            .map { it.toToken() }
    }
}
