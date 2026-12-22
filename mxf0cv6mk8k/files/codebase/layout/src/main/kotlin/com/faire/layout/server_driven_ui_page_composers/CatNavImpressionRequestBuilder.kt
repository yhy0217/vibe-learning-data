package com.faire.layout.server_driven_ui_page_composers

import com.faire.browse.util.ContainerNameUtils
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.proto.data.ClientPlatformType
import com.faire.proto.data.NavigationLink
import com.faire.proto.data.PaginationData
import com.faire.proto.data.ProductFirstCatNavRequest
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.SearchBrandsCatNavRequest

private const val DEFAULT_PAGE_NUMBER = 1L
private const val DEFAULT_PAGE_SIZE = 36L
private const val WEB_CAT_NAV_PRODUCT_GRID_CONTAINER_NAME = "marketplace_maker_grid"

/**
 * Builds the catnav search requests stored on the impression request row of the CatNav category grid.
 */
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal object CatNavImpressionRequestBuilder {
    fun buildProductRequest(
        navigationPath: String,
        requestPaginationData: RequestPaginationData?,
        filterKeys: List<String>,
        returnRetrievalAndRankingDebugInfo: Boolean,
        requestInformation: RequestInformation?,
    ): ProductFirstCatNavRequest {
        return ProductFirstCatNavRequest(
            category = navigationPath,
            paginationData = paginationData(requestPaginationData),
            containerName = productContainerName(requestInformation),
            returnRetrievalAndRankingDebugInfo = returnRetrievalAndRankingDebugInfo,
            filterKeys = filterKeys,
            returnOnlyNewProducts = false,
        )
    }

    fun buildBrandRequest(
        navigationPath: String,
        requestPaginationData: RequestPaginationData?,
        filterKeys: List<String>,
        retailerToken: String?,
    ): SearchBrandsCatNavRequest {
        return SearchBrandsCatNavRequest(
            navigationPathIdentifier = navigationPath,
            paginationData = paginationData(requestPaginationData),
            filterKeys = filterKeys,
            retailerToken = retailerToken,
        )
    }

    private fun paginationData(requestPaginationData: RequestPaginationData?): PaginationData {
        return PaginationData(
            pageNumber = requestPaginationData?.pageNumber ?: DEFAULT_PAGE_NUMBER,
            pageSize = requestPaginationData?.pageSize ?: DEFAULT_PAGE_SIZE,
        )
    }

    private fun productContainerName(requestInformation: RequestInformation?): String? {
        if (requestInformation?.isMobileApp != true) return WEB_CAT_NAV_PRODUCT_GRID_CONTAINER_NAME
        val clientPlatformType = if (requestInformation.isAndroidApp) {
            ClientPlatformType.APP_ANDROID
        } else {
            ClientPlatformType.APP_IOS
        }
        return ContainerNameUtils.buildContainerNameFromClientPlatformType(
            navigationType = NavigationLink.NavigationType.PRODUCT,
            clientPlatformType = clientPlatformType,
        )
    }
}
