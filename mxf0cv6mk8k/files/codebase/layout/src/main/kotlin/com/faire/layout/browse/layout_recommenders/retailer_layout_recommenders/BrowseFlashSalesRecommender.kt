package com.faire.layout.browse.layout_recommenders.retailer_layout_recommenders

import com.faire.capabilities.CapabilitiesClient
import com.faire.capabilities.CapabilitiesClient.CapabilityResult
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.category.navigation.NavigationTreeSetting.FLASH_SALES_POWER_USER_250219
import com.faire.common.Token
import com.faire.common.TokenType.FLASH_SALE
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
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
import com.faire.proto.data.LayoutElement.Placement.BELOW_BREADCRUMB
import com.faire.proto.data.LayoutElement.Platform.APP
import com.faire.proto.data.LayoutElement.Platform.WEB
import com.faire.proto.data.LayoutElement.Type.SMALL_FLASH_SALE_CAROUSEL
import com.faire.recommendations.GenericRecommender
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.fromLayoutRetailer
import com.faire.retailers.SaleC1FlashSalesCarouselEligibilityDataProvider
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Recommender for the flash sales carousel on browse pages
 */
@Singleton
@TagProductArea(ProductArea.FLASH_SALES)
internal class BrowseFlashSalesRecommender @Inject internal constructor(
    private val settings: Settings,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val browseConfigFetcher: BrowseConfigFetcher,
    private val layoutElementTranslator: LayoutElementTranslator,
    private val warehouseSaleManager: WarehouseSaleManager,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val saleC1FlashSalesCarouselEligibilityDataProvider: SaleC1FlashSalesCarouselEligibilityDataProvider,
    private val genericFlashSaleTokenRecommenderFactory: GenericRecommender.Factory<Token<FLASH_SALE>>,
    private val capabilitiesClient: CapabilitiesClient,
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

        return listOf(APP, WEB).map { platform ->
            LayoutElement(
                ctaText = layoutElementTranslator.get("layout.category_page_sales_hub_c1.flash_deals.cta_text"),
                ctaLink = urlFactoryBuilderProvider.get().build(true).flashSales().toString(),
                retailerIdentifier = retailerToken,
                type = SMALL_FLASH_SALE_CAROUSEL,
                tokens = flashSaleTokens.map { it.id },
                displayPage = CATEGORY_PAGE,
                categoryPageIdentifier = browseIdentifier,
                placement = BELOW_BREADCRUMB,
                platform = platform,
            )
        }
    }

    override fun updateOrRemoveBrowseLayout(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        return layoutElement.takeIf { shouldShowFlashSalesCarousel(context) }
    }

    private fun shouldShowFlashSalesCarousel(context: LayoutCompilerContext): Boolean {
        if (warehouseSaleManager.isSaleOn()) return false

        val sessionData = context.sessionData
        val userToken = sessionData.userToken ?: return false
        val canPlaceOrder = capabilitiesClient.hasCapabilities(
            userToken = userToken,
            accountUserToken = sessionData.accountUserToken,
            capabilitiesRequired = setOf(CapabilityEnum.RETAILER_PLACE_ORDER),
        ).capabilityResult
        if (canPlaceOrder != CapabilityResult.HAS_CAPABILITIES) return false

        return settings.get(context.retailerToken, FLASH_SALES_POWER_USER_250219)
            || saleC1FlashSalesCarouselEligibilityDataProvider.isRetailerEligible(context.retailerToken)
    }
}
