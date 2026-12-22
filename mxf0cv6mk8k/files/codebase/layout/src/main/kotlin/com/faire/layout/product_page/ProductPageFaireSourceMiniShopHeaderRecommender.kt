package com.faire.layout.product_page

import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.layout.LayoutSetting.LAYOUT_ELEMENT_DATA_MIN_LIMIT
import com.faire.layout.OnClickEventNames
import com.faire.layout.components.FaireSourceMiniShopComponentProvider
import com.faire.layout.components.FaireSourceMiniShopSource
import com.faire.layout.recommendations.FaireSourceProductsService
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUISingleComponentCustomConvertibleRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.typedRequest
import com.faire.proto.data.Component
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.SearchFaireSourceProductsRequest.FaireSourceSurface
import com.faire.settings.Settings
import com.squareup.wire.Message
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import kotlin.reflect.KClass

/**
 * Recommends the Faire Source mini shop header for the product page.
 * Only shows when viewing an FBF brand's product and the retailer is FBF-eligible.
 */
@Singleton
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class ProductPageFaireSourceMiniShopHeaderRecommender @Inject constructor(
    private val faireSourceHeaderComponentProvider: FaireSourceMiniShopComponentProvider,
    private val faireSourceProductsService: FaireSourceProductsService,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
    private val layoutCompilerContextProvider: ActionScoped<LayoutCompilerContext>,
    private val settings: Settings,
) : ProductPageLayoutElementRecommender(), SDUISingleComponentCustomConvertibleRecommender {
    override val config = super.config.copy(shuffleTokens = true)

    override fun getUnpopulatedElement(): LayoutElement? {
        return LayoutElement(
            type = LayoutElement.Type.FAIRE_SOURCE_MINI_SHOP_HEADER,
            onClickEventName = OnClickEventNames.PDP_FAIRE_SOURCE_MINI_SHOP_HEADER,
        )
    }

    override fun updateOrRemoveElementUnsafe(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        val retailerToken = context.retailerToken
        val brandToken = context.brand?.token?.toToken<BRAND>() ?: return null
        val productToken = context.productToken ?: return null

        val isFbfBrandAndRetailer = context.brand?.fulfilledByFaireStatus?.let { status ->
            faireFulfillmentEligibilityChecker.isFbfBenefitsBrandStatusAndRetailer(
                fulfilledByFaireStatus = status,
                retailerToken = retailerToken,
            )
        } ?: false

        if (!isFbfBrandAndRetailer) {
            return null
        }

        val request = context.typedRequest<ProductPageLayoutRequest>() ?: return null
        if (request.isSDUI != true) return null

        val minProductsToShow = settings.get(LAYOUT_ELEMENT_DATA_MIN_LIMIT)

        // Only show header if at least minProductsToShow products exist for the grid
        val rankedProducts = faireSourceProductsService.getRankedProducts(
            retailerToken = retailerToken,
            brandToken = brandToken,
            maxProducts = ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender.MAXIMUM_RECOMMENDATION_TILES,
            productToken = productToken,
            requestId = context.requestId,
            surface = FaireSourceSurface.FAIRE_SOURCE_PDP_MINI_SHOP,
        )
        if (rankedProducts.size < minProductsToShow) {
            return null
        }

        return layoutElement
    }

    override fun getConvertedSDUIComponentClass(
        layoutElement: LayoutElement,
    ): KClass<out Message<*, Nothing>>? = HeaderComponent::class

    override fun finalizeSDUIComponent(
        conversionInput: LayoutElementConversionInput,
        baseComponent: Component,
    ): Component? {
        val context = layoutCompilerContextProvider.get()
        val brandToken = context.brand?.token?.toToken<BRAND>() ?: return null
        val productToken = context.identifier?.toToken<PRODUCT>() ?: return null
        val brandName = context.brand?.name ?: return null
        val requestId = context.requestId ?: return null
        val headerComponent = faireSourceHeaderComponentProvider.getHeaderComponent(
            brandToken = brandToken,
            productToken = productToken,
            brandName = brandName,
            requestId = requestId,
            source = FaireSourceMiniShopSource.PRODUCT_PAGE,
            isMobileApp = isMobileApp(),
        )

        return headerComponent
    }
}
