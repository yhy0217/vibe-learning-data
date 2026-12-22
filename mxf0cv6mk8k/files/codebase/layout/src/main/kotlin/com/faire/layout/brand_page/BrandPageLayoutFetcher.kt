package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionDataProvider
import com.faire.layout.CoreLayoutSetting.BRAND_PAGE_GRID_SDUI_ENABLED_260706
import com.faire.layout.LayoutSetting.LAYOUT_ELEMENT_DATA_LIMIT_220420
import com.faire.layout.OnClickEventNames.BRAND_PAGE_BUY_FROM_SAMPLES_CAROUSEL
import com.faire.proto.data.BrandPageLayoutRequest
import com.faire.proto.data.BrandPageLayoutRequest.CarouselsToReturn.ALL_CAROUSELS
import com.faire.proto.data.BrandPageLayoutRequest.CarouselsToReturn.BOTTOM_CAROUSELS
import com.faire.proto.data.BrandPageLayoutRequest.CarouselsToReturn.NOT_BOTTOM_CAROUSELS
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Type.BUY_FROM_SAMPLES_CAROUSEL
import com.faire.proto.data.ViewLayout
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.math.min

@Singleton
class BrandPageLayoutFetcher @Inject internal constructor(
    private val brandPageLayoutCompiler: BrandPageLayoutCompiler,
    private val settings: Settings,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val sessionDataProvider: SessionDataProvider,
) {
    fun getElements(
        request: BrandPageLayoutRequest,
        requestId: String,
        brandToken: Token<BRAND>,
    ): List<LayoutElement> {
        if (shouldReturnEmptyBottomCarousels(request)) {
            return listOf()
        }
        val effectiveRequest = rewriteAllCarouselsInTreatment(request)
        val defaultContainerTileLimit = getTileLimit(effectiveRequest)

        val elements = brandPageLayoutCompiler.getLayoutElements(
            identifier = brandToken.id,
            request = effectiveRequest,
            requestId = requestId,
            defaultContainerTileLimit = defaultContainerTileLimit,
        ).map { element ->
            /**
             * We use HIGHLIGHT_PRODUCTS_CAROUSEL to get leanProductTiles during enrichment, but all clients require the
             * type to be BUY_FROM_SAMPLES_CAROUSEL.
             */
            if (element.onClickEventName == BRAND_PAGE_BUY_FROM_SAMPLES_CAROUSEL) {
                element.copy(type = BUY_FROM_SAMPLES_CAROUSEL)
            } else {
                element
            }
        }

        return if (actionScopedRequestInformation.getOrThrow().isIosApp) {
            hackInTokens(elements)
        } else {
            elements
        }
    }

    fun getSDUIPage(
        request: BrandPageLayoutRequest,
        brandToken: Token<BRAND>,
    ): ViewLayout {
        if (shouldReturnEmptyBottomCarousels(request)) {
            return ViewLayout()
        }
        val effectiveRequest = rewriteAllCarouselsInTreatment(request)
        val defaultContainerTileLimit = getTileLimit(effectiveRequest)

        return brandPageLayoutCompiler.getSDUIPage(
            request = effectiveRequest,
            identifier = brandToken.id,
            defaultContainerTileLimit = defaultContainerTileLimit,
        )
    }

    private fun shouldReturnEmptyBottomCarousels(request: BrandPageLayoutRequest): Boolean {
        if (!isInfiniteScrollTreatment()) {
            return false
        }
        val carouselsToReturn = request.carouselsToReturn
        return carouselsToReturn == null || carouselsToReturn == BOTTOM_CAROUSELS
    }

    private fun rewriteAllCarouselsInTreatment(request: BrandPageLayoutRequest): BrandPageLayoutRequest {
        if (!isInfiniteScrollTreatment() || request.carouselsToReturn != ALL_CAROUSELS) {
            return request
        }
        return request.copy(carouselsToReturn = NOT_BOTTOM_CAROUSELS)
    }

    private fun isInfiniteScrollTreatment(): Boolean {
        val sessionData = sessionDataProvider.get() ?: return false
        if (!settings.get(sessionData, BRAND_PAGE_GRID_SDUI_ENABLED_260706)) {
            return false
        }
        return BrandPageInfiniteScrollEligibility.isEnabled(settings, sessionData)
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

    private fun getTileLimit(request: BrandPageLayoutRequest): Int {
        val defaultElementDataLimitSize = settings.get(LAYOUT_ELEMENT_DATA_LIMIT_220420)

        return if (request.layoutElementsDataLimit != null) {
            min(request.layoutElementsDataLimit!!, defaultElementDataLimitSize)
        } else {
            defaultElementDataLimitSize
        }
    }
}
