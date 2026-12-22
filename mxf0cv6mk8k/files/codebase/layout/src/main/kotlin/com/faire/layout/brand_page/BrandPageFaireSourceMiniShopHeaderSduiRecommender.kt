package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.LayoutSetting.LAYOUT_ELEMENT_DATA_MIN_LIMIT
import com.faire.layout.OnClickEventNames
import com.faire.layout.components.FaireSourceMiniShopComponentProvider
import com.faire.layout.components.FaireSourceMiniShopSource
import com.faire.layout.recommendations.FaireSourceProductsService
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentRecommenderDataDynamoProvider
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Platform
import com.faire.proto.data.SearchFaireSourceProductsRequest.FaireSourceSurface
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Emits the brand page Faire Source mini shop header as an SDUI [Component] directly.
 *
 * Also supports the legacy `POST /api/v3/layout/brand-page` path via
 * [LayoutCompilerContext.convertToLegacyLayoutElementComponents].
 *
 * Eligibility: FBF brand + FBF-eligible retailer, and only show when at least
 * [LAYOUT_ELEMENT_DATA_MIN_LIMIT] grid products exist. Data fetching via
 * [FaireSourceProductsService] and render via [FaireSourceMiniShopComponentProvider].
 */
@Singleton
@TagProductArea(ProductArea.FAIRE_SOURCE)
class BrandPageFaireSourceMiniShopHeaderSduiRecommender @Inject internal constructor(
    private val faireSourceHeaderComponentProvider: FaireSourceMiniShopComponentProvider,
    private val faireSourceProductsService: FaireSourceProductsService,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
    private val genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
    private val settings: Settings,
) : ComponentProducerRecommender<BrandPageFaireSourceMiniShopHeaderUpdatedData>(), BrandPageRecommender {

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? = produced(context) {
        resolveUpdatedData(context)
    }

    internal fun resolveUpdatedData(
        context: LayoutCompilerContext,
    ): BrandPageFaireSourceMiniShopHeaderUpdatedData? {
        if (RetailerSessionData.fromSessionData(context.sessionData) == null) return null

        val retailerToken = context.retailerTokenOptional ?: return null
        val brandToken = context.brandPageToken
        val brandName = context.brand?.name ?: return null
        val requestId = context.requestId ?: return null

        val isFbfBrandAndRetailer = faireFulfillmentEligibilityChecker.isFbfBenefitsBrandStatusAndRetailer(
            fulfilledByFaireStatus = context.brand?.fulfilledByFaireStatus ?: FulfilledByFaireStatusType.NOT_ENROLLED,
            retailerToken = retailerToken,
        )
        if (!isFbfBrandAndRetailer) {
            return null
        }

        val minProductsToShow = settings.get(LAYOUT_ELEMENT_DATA_MIN_LIMIT)

        // Only show the header when the grid will render: at least minProductsToShow products exist.
        val rankedProducts = faireSourceProductsService.getRankedProducts(
            retailerToken = retailerToken,
            brandToken = brandToken,
            maxProducts = BrandPageFaireSourceMiniShopProductGridSduiRecommender.MAXIMUM_RECOMMENDATION_TILES,
            productToken = null,
            requestId = requestId,
            surface = FaireSourceSurface.FAIRE_SOURCE_BRAND_PAGE_MINI_SHOP,
        )
        if (rankedProducts.size < minProductsToShow) {
            return null
        }

        return BrandPageFaireSourceMiniShopHeaderUpdatedData(
            brandToken = brandToken,
            brandName = brandName,
            requestId = requestId,
            isMobileApp = context.platform == Platform.APP,
        )
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: BrandPageFaireSourceMiniShopHeaderUpdatedData,
        batch: TileBatch,
    ): List<Component> {
        if (context.convertToLegacyLayoutElementComponents) {
            val layoutElement = LayoutElement(
                type = LayoutElement.Type.FAIRE_SOURCE_MINI_SHOP_HEADER,
                onClickEventName = OnClickEventNames.BRAND_PAGE_FAIRE_SOURCE_MINI_SHOP_HEADER,
                displayPage = context.displayPage,
                identifier = ComponentRecommenderDataDynamoProvider.GLOBAL,
            )
            return listOf(
                genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
                    layoutElement,
                    context.requestId,
                ).toLegacyComponent(),
            )
        }

        val headerComponent = faireSourceHeaderComponentProvider.getHeaderComponent(
            brandToken = data.brandToken,
            productToken = null,
            brandName = data.brandName,
            requestId = data.requestId,
            source = FaireSourceMiniShopSource.BRAND_PAGE,
            isMobileApp = data.isMobileApp,
            responsiveHorizontalSpacing = FaireSourceMiniShopComponentProvider.BRAND_PAGE_HORIZONTAL_SPACING,
        )
        return listOf(headerComponent)
    }
}

data class BrandPageFaireSourceMiniShopHeaderUpdatedData(
    override val recommenderClassName: String? = null,
    override val onClickEventName: String? = null,
    val brandToken: Token<BRAND>,
    val brandName: String,
    val requestId: String,
    val isMobileApp: Boolean,
) : RecommenderData {
    override val identifier: String? = null
    override val type: ComponentType? = null
}
