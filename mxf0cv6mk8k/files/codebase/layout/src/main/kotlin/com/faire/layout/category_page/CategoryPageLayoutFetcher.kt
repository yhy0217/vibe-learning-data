package com.faire.layout.category_page

import com.faire.api.ApiException
import com.faire.common.RetailerToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutSetting.LAYOUT_ELEMENT_DATA_LIMIT_220420
import com.faire.layout.server_driven_ui_page_composers.SDUIBrowsePageComposer
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.CategoryPageLayoutRequest.PageType.PREORDER_PAGE
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ViewLayout
import com.faire.proto.data.ViewLayoutPlacement
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.math.min

private val pageTypesWithNoLayoutElements = setOf(PREORDER_PAGE)

/**
 * Composer for the layout of a category page when the user is logged in.
 */
@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CategoryPageLayoutFetcher @Inject internal constructor(
    private val categoryPageLayoutCompiler: CategoryPageLayoutCompiler,
    private val sduiBrowsePageComposer: SDUIBrowsePageComposer,
    private val retailerTokenProvider: ActionScopedOptional<RetailerToken>,
    private val settings: Settings,
) {
    fun getElements(request: CategoryPageLayoutRequest, requestId: String): List<LayoutElement> {
        val pageType = request.pageType ?: return listOf()
        val pathIdentifier by lazy { request.pathIdentifier!! }

        if (pageType in pageTypesWithNoLayoutElements) {
            return listOf()
        }

        val retailerToken = retailerTokenProvider.getIfInScope()?.token
            ?: throw ApiException.badRequest("retailer is logged out")

        return categoryPageLayoutCompiler.getLayoutElements(
            identifier = retailerToken.id,
            secondaryIdentifier = pathIdentifier,
            request = request,
            requestId = requestId,
            defaultContainerTileLimit = getElementDataLimitSize(request),
        )
    }

    fun getSDUIPage(request: CategoryPageLayoutRequest, requestId: String): ViewLayout {
        val pageType = request.pageType ?: return ViewLayout()
        val pathIdentifier by lazy { request.pathIdentifier!! }

        // FPS (Filterable Paginated Section) requests don't need layout elements -
        // the section is populated via a separate paginated API call
        if (request.viewLayoutPlacement == ViewLayoutPlacement.FPS) {
            return sduiBrowsePageComposer.getSDUIPage(request, requestId, listOf())
        }

        if (pageType in pageTypesWithNoLayoutElements) {
            return ViewLayout()
        }

        val retailerToken = retailerTokenProvider.getIfInScope()?.token
            ?: throw ApiException.badRequest("retailer is logged out")

        return categoryPageLayoutCompiler.getSDUIPage(
            identifier = retailerToken.id,
            secondaryIdentifier = pathIdentifier,
            request = request,
            defaultContainerTileLimit = getElementDataLimitSize(request),
        )
    }

    private fun getElementDataLimitSize(request: CategoryPageLayoutRequest): Int {
        val defaultElementDataLimitSize = settings.get(LAYOUT_ELEMENT_DATA_LIMIT_220420)
        val requestElementDataLimitSize = request.layoutElementsDataLimit
            ?: return defaultElementDataLimitSize
        return min(requestElementDataLimitSize, defaultElementDataLimitSize)
    }
}
