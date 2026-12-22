package com.faire.layout.product_page

import com.faire.api.requireRequestNotNull
import com.faire.common.RetailerToken
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.common.toTokenOrNull
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.enrichment.products.ShouldShowVerticalImageChecker
import com.faire.events.ImpressionsRecorder
import com.faire.layout.LayoutSetting.LAYOUT_ELEMENT_DATA_LIMIT_220420
import com.faire.layout.OnClickEventNames.MINI_BRAND_FREQUENTLY_BOUGHT_TOGETHER
import com.faire.layout.OnClickEventNames.PDP_MORE_FROM_MAKER
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Type.LARGE_PRODUCT_GRID
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.ProductPageMoreFromBrandWithLeanResponse
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.math.min

@Singleton
class ConsolidatedProductPageLayoutFetcher @Inject internal constructor(
    private val loggedOutProductPageLayoutCompiler: LoggedOutProductPageLayoutCompiler,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val settings: Settings,
    private val productPageMiniShopBrandInfoFetcher: ProductPageMiniShopBrandInfoFetcher,
    private val retailerTokenProvider: ActionScopedOptional<RetailerToken>,
    private val shouldShowVerticalImageChecker: ShouldShowVerticalImageChecker,
) : ProductPageLayoutFetcher {
    override fun getLayoutElements(
        request: ProductPageLayoutRequest,
        requestId: String,
    ): List<LayoutElement> {
        val productToken = request.productToken?.toTokenOrNull<PRODUCT>()
        requireRequestNotNull(productToken) { "Must include a product token in the request" }

        val elements = loggedOutProductPageLayoutCompiler.getLayoutElements(
            identifier = productToken.id,
            requestId = requestId,
            request = request,
            defaultContainerTileLimit = getLayoutElementDataLimit(request),
            pageTemplate = loggedOutProductPageLayoutCompiler.layoutElementsPageTemplate,
        )

        return if (actionScopedRequestInformation.getOrThrow().isIosApp) {
            hackInTokens(elements)
        } else {
            elements
        }
    }

    override fun getLegacyMiniShopResponse(
        request: ProductPageLayoutRequest,
    ): ProductPageMoreFromBrandWithLeanResponse {
        val productToken = requireRequestNotNull(request.productToken) {
            "Must include a product token in the request"
        }
        val requestId = ImpressionsRecorder.generateRequestId()

        val elements = loggedOutProductPageLayoutCompiler.getLayoutElements(
            identifier = productToken,
            request = request,
            requestId = requestId,
            defaultContainerTileLimit = getLayoutElementDataLimit(request),
            pageTemplate = loggedOutProductPageLayoutCompiler.legacyMiniShopPageTemplate,
        )

        val gridElement = elements.singleOrNull()?.takeIf { it.isLegacyMiniShopProductGridResponse() }
        val leanBrandInfo = productPageMiniShopBrandInfoFetcher.getBrandInfo(
            productToken = productToken.toToken(),
            retailerToken = retailerTokenProvider.getIfInScope()?.token,
            grid = gridElement,
        )

        val shouldShowVerticalImagery = leanBrandInfo?.brandToken?.toToken<BRAND>()?.let { brandToken ->
            shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brandToken)
        }

        return if (gridElement != null) {
            ProductPageMoreFromBrandWithLeanResponse(
                brandInfo = leanBrandInfo,
                productTiles = gridElement.layoutElementData.mapNotNull { it.leanProductTile },
                requestId = requestId,
                showVerticalImagery = shouldShowVerticalImagery,
            )
        } else {
            ProductPageMoreFromBrandWithLeanResponse(
                brandInfo = leanBrandInfo,
                miniBrandShopCarousels = elements,
                requestId = requestId,
                showVerticalImagery = shouldShowVerticalImagery,
            )
        }
    }

    // The iOS app requires a `token` field to be provided for each `LayoutElement`
    // It just has to be unique per response
    private fun hackInTokens(elements: List<LayoutElement>): List<LayoutElement> {
        val tokenPrefix = TokenType.LAYOUT_ELEMENT.prefix
        return elements.mapIndexed { idx, element ->
            if (element.token == null) {
                element.copy(token = "${tokenPrefix}_$idx")
            } else {
                element
            }
        }
    }

    private fun getLayoutElementDataLimit(request: ProductPageLayoutRequest): Int {
        val defaultElementDataLimit = settings.get(LAYOUT_ELEMENT_DATA_LIMIT_220420)
        val requestDataLimit = request.layoutElementsDataLimit ?: defaultElementDataLimit
        return min(requestDataLimit, defaultElementDataLimit)
    }
}

private fun LayoutElement.isLegacyMiniShopProductGridResponse(): Boolean {
    if (type != LARGE_PRODUCT_GRID) return false
    return onClickEventName?.contains(PDP_MORE_FROM_MAKER) == true ||
        onClickEventName == MINI_BRAND_FREQUENTLY_BOUGHT_TOGETHER
}
