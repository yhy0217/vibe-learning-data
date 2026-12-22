package com.faire.layout.category_page.global_layout_recommenders

import com.faire.category.ShowroomCategoriesProvider
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.ShowroomLayoutCompilerConstants.MAX_NUMBER_OF_PRODUCTS_ON_SHOP_PRODUCTS_BANNER
import com.faire.layout.ShowroomPageHelper
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.typedRequest
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.recommendations.GenericRecommender
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.fromLayoutRetailer
import com.faire.recommendations.recommenders.product.fetcher.CatNavSearchProductFetcher
import com.faire.recommendations.recommenders.product.filter_applier.BrandRestrictionProductFilterApplier
import com.faire.recommendations.recommenders.product.filter_applier.IneligiblePreorderProductFilterApplier
import com.faire.recommendations.recommenders.product.filter_applier.ZipCodeProtectionProductFilterApplier
import com.faire.search.apparel.RetailerApparelPricePointDynamoBackedDataProvider
import com.faire.search.filters.SearchFilterKeys
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * LayoutElement-free resolver for the showroom mobile product banner. Encapsulates the per-request
 * eligibility checks (sorting-only filters, mid-price-point-plus retailer, showroom-category
 * resolution) and the product-token fetch used by
 * [CategoryPageShowroomMobileProductLayoutSduiRecommenderV2]. Returns null when the banner should
 * not be shown.
 */
@Singleton
internal class CategoryPageShowroomMobileProductBannerFetcher @Inject internal constructor(
    private val retailerApparelPricePointDynamoBackedDataProvider: RetailerApparelPricePointDynamoBackedDataProvider,
    private val showroomPageHelper: ShowroomPageHelper,
    private val genericProductTokenRecommenderFactory: GenericRecommender.Factory<Token<PRODUCT>>,
    private val showroomCategoriesProvider: ShowroomCategoriesProvider,
    private val catNavSearchProductFetcherFactory: CatNavSearchProductFetcher.Factory,
    private val ineligiblePreorderProductFilterApplierFactory: IneligiblePreorderProductFilterApplier.Factory,
    private val brandRestrictionProductFilterApplierFactory: BrandRestrictionProductFilterApplier.Factory,
    private val zipCodeProtectionProductFilterApplierFactory: ZipCodeProtectionProductFilterApplier.Factory,
) {
    /**
     * Resolves the showroom banner for [categoryPageIdentifier], or null when the retailer is not
     * eligible (non-sorting filters applied, not mid-price-point-plus, no showroom node / cta link)
     * or no products are returned. [sourceName] is forwarded to the generic recommender for
     * attribution.
     */
    fun fetch(
        context: LayoutCompilerContext,
        categoryPageIdentifier: String,
        sourceName: String,
    ): Result? {
        val retailer = context.retailer ?: return null
        val recommenderRetailer = RecommenderRetailer.fromLayoutRetailer(retailer)
        val filterKeys = context.typedRequest<CategoryPageLayoutRequest>()!!.filterKeys
        if (filterKeys.any { !it.startsWith(SearchFilterKeys.SORTING_KEY_PREFIX) }) return null

        val retailerToken = context.retailerToken
        if (!retailerApparelPricePointDynamoBackedDataProvider.isMidPricePointPlusRetailer(retailerToken.id)) {
            return null
        }

        val navigationTree = context.navigationTree
        val showroomNode = showroomCategoriesProvider.findShowroomCategory(
            retailerToken = retailerToken,
            realPathIdentifier = categoryPageIdentifier,
            retailerNavigationTree = navigationTree,
        ) ?: return null
        val ctaLink = showroomPageHelper.getShowroomCategoryPageUrl(showroomNode, navigationTree) ?: return null
        val showroomProductTokens = genericProductTokenRecommenderFactory
            .create(retailer = recommenderRetailer, sourceName = sourceName)
            .getFromDataSources(
                listOf(
                    catNavSearchProductFetcherFactory.create(
                        audience = recommenderRetailer,
                        data = CatNavSearchProductFetcher.CatNavSearchProductFetcherData(
                            categoryPathIdentifier = showroomNode.pathIdentifier!!,
                        ),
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
                    data = BrandRestrictionProductFilterApplier.BrandRestrictionProductFilterApplierData(),
                ),
            )
            .filterWith(
                zipCodeProtectionProductFilterApplierFactory.create(
                    audience = recommenderRetailer,
                    data = ZipCodeProtectionProductFilterApplier.ZipCodeProtectionProductFilterApplierData(),
                ),
            )
            .takeResults(
                minResult = MAX_NUMBER_OF_PRODUCTS_ON_SHOP_PRODUCTS_BANNER,
                maxResult = MAX_NUMBER_OF_PRODUCTS_ON_SHOP_PRODUCTS_BANNER,
            ) ?: listOf()
        if (showroomProductTokens.isEmpty()) {
            return null
        }
        return Result(ctaLink = ctaLink, productTokens = showroomProductTokens)
    }

    data class Result(
        val ctaLink: String,
        val productTokens: List<Token<PRODUCT>>,
    )
}
