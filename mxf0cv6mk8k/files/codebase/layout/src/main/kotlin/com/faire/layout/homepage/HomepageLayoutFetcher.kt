package com.faire.layout.homepage

import com.faire.proto.data.LayoutElement
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.ViewLayout
import com.faire.proto.layout.LayoutRetailer

/**
 * Interface for fetching layout elements for the homepage.
 */
interface HomepageLayoutFetcher {
    fun getSDUIPage(
        identifier: String,
        secondaryIdentifier: String? = null,
        defaultContainerTileLimit: Int? = null,
        enableSyncRegenerate: Boolean = true,
        displayPage: LayoutElement.DisplayPage = LayoutElement.DisplayPage.HOMEPAGE,
        paginationData: RequestPaginationData? = null,
        retailer: LayoutRetailer? = null,
        returnRetrievalAndRankingDebugInfo: Boolean = false,
    ): ViewLayout
}
