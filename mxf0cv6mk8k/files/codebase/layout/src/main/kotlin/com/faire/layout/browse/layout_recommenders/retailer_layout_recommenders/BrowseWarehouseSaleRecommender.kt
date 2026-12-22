package com.faire.layout.browse.layout_recommenders.retailer_layout_recommenders

import com.faire.category.CategoryTreeProviderUtils
import com.faire.common.Token
import com.faire.common.TokenType.FLASH_SALE
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.flash_sales.WarehouseSaleManager
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.browse.layout_recommenders.BrowseRetailerLayoutElementRecommender
import com.faire.layout.browse.utils.BrowseConfigFetcher
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage.CATEGORY_PAGE
import com.faire.proto.data.LayoutElement.Platform.APP
import com.faire.proto.data.LayoutElement.Platform.WEB
import com.faire.proto.data.UserGroup
import com.faire.recommendations.GenericRecommender
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.fromLayoutRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Recommender for the warehouse sale carousel on browse pages
 */
@Singleton
@TagProductArea(ProductArea.FLASH_SALES)
internal class BrowseWarehouseSaleRecommender @Inject internal constructor(
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val browseConfigFetcher: BrowseConfigFetcher,
    private val layoutElementTranslator: LayoutElementTranslator,
    private val warehouseSaleManager: WarehouseSaleManager,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val genericFlashSaleTokenRecommenderFactory: GenericRecommender.Factory<Token<FLASH_SALE>>,
    private val categoryTreeProviderUtils: CategoryTreeProviderUtils,
) : BrowseRetailerLayoutElementRecommender() {

    override val config = RecommenderConfig(
        shuffleTokens = false,
    )

    override fun recommendBrowseLayout(retailerToken: String, browseIdentifier: String): List<LayoutElement> {
        val layoutRetailer = layoutEntitiesProvider.getLayoutRetailer(retailerToken.toToken<RETAILER>())
            ?: return listOf()
        val recommenderRetailer = RecommenderRetailer.fromLayoutRetailer(layoutRetailer)
        val flashSaleTokens = browseConfigFetcher.getRecommendation(
            audience = recommenderRetailer,
            browseIdentifier = browseIdentifier,
            componentIdentifier = javaClass.simpleName,
            genericRecommenderFactory = genericFlashSaleTokenRecommenderFactory,
        )
        if (flashSaleTokens.isNullOrEmpty()) return listOf()
        val isApparel = categoryTreeProviderUtils.getRetailerUserGroup(retailerToken.toToken()) == UserGroup.APPAREL

        return listOf(APP, WEB).map { platform ->
            LayoutElement(
                ctaText = layoutElementTranslator.get("warehouse_sale.fixed_tile.home_feed_tile.cta_text"),
                ctaLink = getCtaLink(isApparel = isApparel),
                retailerIdentifier = retailerToken,
                type = LayoutElement.Type.WAREHOUSE_SALE_CAROUSEL,
                tokens = flashSaleTokens.map { it.id },
                displayPage = CATEGORY_PAGE,
                categoryPageIdentifier = browseIdentifier,
                placement = LayoutElement.Placement.BELOW_BREADCRUMB,
                platform = platform,
            )
        }
    }

    override fun updateOrRemoveBrowseLayout(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        return layoutElement.takeIf { shouldShowWarehouseSaleCarousel(context) }
    }

    private fun shouldShowWarehouseSaleCarousel(context: LayoutCompilerContext): Boolean {
        if (!warehouseSaleManager.isSaleOn()) return false
        val retailer = context.retailer ?: return false
        if (!warehouseSaleManager.isRetailerEligibleForWarehouseSale(
                retailerOwnerUserToken = retailer.ownerUserToken!!.toToken(),
                retailerCountry = retailer.countryCode,
                retailerCreatedAt = retailer.createdAtMillis!!.toDateTime(),
            )
        ) {
            return false
        }
        if (context.platform == APP && !warehouseSaleManager.isAppVersionEligibleForWarehouseSale()) return false
        // Check to hide redistribution channels already done in BackendFlashAndWarehouseSaleFetcher

        return true
    }

    private fun getCtaLink(isApparel: Boolean): String {
        return urlFactoryBuilderProvider.get().build(viewOnTheWeb = true).warehouseSale(
            if (isApparel) {
                warehouseSaleManager.warehouseSaleApparelPath()
            } else {
                warehouseSaleManager.warehouseSalePath()
            },
        ).toString()
    }
}
