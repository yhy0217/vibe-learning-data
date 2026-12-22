package com.faire.layout_compiler.producers

import com.faire.category.CategoryTree
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FLASH_SALE
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LayoutElementRecommenderDataInterface
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.copy
import com.faire.layout_compiler.getRecommenderByContext
import com.faire.layout_compiler.getTokenType
import com.faire.layout_compiler.layout_enrichment.RecommenderDataFilter
import com.faire.layout_compiler.producers.FinalUpdatedRecommenderDataProducer.FinalUpdatedRecommenderData
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.FlashSale
import com.faire.proto.data.LayoutProduct
import com.faire.proto.layout.LayoutBrand
import com.faire.restricted_products.RestrictedProductRule
import com.faire.search.brands.BrandExclusionRule
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

@Singleton
class FilteredRecommenderDataProducer @Inject internal constructor(
    private val layoutElementTranslator: LayoutElementTranslator,
    private val recommenderDataFilter: RecommenderDataFilter,
) : Producer {
    @Produces
    fun produces(
        @Batched(1)
        @FinalUpdatedRecommenderData updatedRecommenderData: List<RecommenderData>,
        context: LayoutCompilerContext,
        categoryTree: CategoryTree,
        navigationTree: LayoutNavigationTreeProducer.NavigationTree,
        brandsByToken: Map<Token<BRAND>, LayoutBrand>,
        productAndBrandPairByToken: Map<Token<PRODUCT>, Pair<LayoutProduct, LayoutBrand>>,
        flashSaleAndBrandPairByToken: Map<Token<FLASH_SALE>, Pair<FlashSale, LayoutBrand>>,
        zipCodeProtectedBrands: ZipCodeProtectedBrandsProducer.ZipCodeProtectedBrands,
        brandExclusionRules: Set<BrandExclusionRule>,
        restrictedProductRule: RestrictedProductRule,
    ): List<RecommenderData> {
        return updatedRecommenderData.mapNotNull { recommenderData ->
            val recommender = recommenderData.getRecommenderByContext(context)
            filterAndUpdateRecommenderData(
                recommenderData = recommenderData,
                context = context,
                categoryTree = categoryTree,
                navigationTree = navigationTree.tree,
                tokenIdsToBrands = (
                    brandsByToken.mapKeys { it.key.id }
                        + productAndBrandPairByToken.entries.associate { it.value.second.token!! to it.value.second }
                        + flashSaleAndBrandPairByToken.entries.associate { it.value.second.token!! to it.value.second }
                    ),
                tokenIdToProducts = productAndBrandPairByToken.entries.associate { it.key.id to it.value.first },
                tokenIdToFlashSales = flashSaleAndBrandPairByToken.entries.associate { it.key.id to it.value.first },
                zipCodeProtectedBrands = zipCodeProtectedBrands.brandTokens,
                brandExclusionRules = brandExclusionRules,
                restrictedProductRule = restrictedProductRule,
                includeSalesPausedProducts = recommender?.includeSalesPausedProducts() ?: false,
            )
        }
    }

    private fun filterAndUpdateRecommenderData(
        recommenderData: RecommenderData,
        context: LayoutCompilerContext,
        tokenIdsToBrands: Map<String, LayoutBrand>,
        tokenIdToProducts: Map<String, LayoutProduct>,
        tokenIdToFlashSales: Map<String, FlashSale>,
        restrictedProductRule: RestrictedProductRule,
        includeSalesPausedProducts: Boolean,
        categoryTree: CategoryTree? = null,
        navigationTree: CategoryTree? = null,
        zipCodeProtectedBrands: Set<Token<BRAND>>? = null,
        brandExclusionRules: Set<BrandExclusionRule>? = null,
    ): RecommenderData? {
        return if (recommenderData is LayoutElementRecommenderDataInterface) {
            val layoutElement = recommenderData.layoutElement
            // Remove ineligible tokens at real-time and delete the element if insufficient content
            val layoutElementTokenType = layoutElement.getTokenType()
            val filteredElement = if (layoutElementTokenType != null) {
                (
                    recommenderDataFilter.filterOrRemoveRecommenderData(
                        recommenderData = recommenderData,
                        requestId = context.requestId,
                        retailerToken = context.retailerTokenOptional,
                        context = context,
                        tokenIdsToBrands = tokenIdsToBrands,
                        tokenIdToProducts = tokenIdToProducts,
                        tokenIdToFlashSales = tokenIdToFlashSales,
                        categoryTree = categoryTree,
                        navigationTree = navigationTree,
                        zipCodeProtectedBrands = zipCodeProtectedBrands,
                        brandExclusionRules = brandExclusionRules,
                        restrictedProductRule = restrictedProductRule,
                        includeSalesPausedProducts = includeSalesPausedProducts,
                    ) as? LayoutElementRecommenderDataInterface
                    )?.layoutElement
            } else {
                layoutElement
            } ?: return null

            layoutElementTranslator.translate(filteredElement)?.let { recommenderData.copy(layoutElement = it) }
        } else {
            recommenderDataFilter.filterOrRemoveRecommenderData(
                recommenderData = recommenderData,
                requestId = context.requestId,
                retailerToken = context.retailerTokenOptional,
                context = context,
                tokenIdsToBrands = tokenIdsToBrands,
                tokenIdToProducts = tokenIdToProducts,
                tokenIdToFlashSales = tokenIdToFlashSales,
                categoryTree = categoryTree,
                navigationTree = navigationTree,
                zipCodeProtectedBrands = zipCodeProtectedBrands,
                brandExclusionRules = brandExclusionRules,
                restrictedProductRule = restrictedProductRule,
                includeSalesPausedProducts = includeSalesPausedProducts,
            )
        }
    }

    @Qualifier
    @Target(AnnotationTarget.VALUE_PARAMETER)
    @Retention(AnnotationRetention.RUNTIME)
    annotation class FilteredRecommenderData
}
