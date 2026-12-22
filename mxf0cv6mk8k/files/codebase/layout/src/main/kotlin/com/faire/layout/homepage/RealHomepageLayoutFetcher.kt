package com.faire.layout.homepage

import com.faire.layout_compiler.LayoutCompiler
import com.faire.proto.data.HomepageLayoutRequest
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage.FAIRE_MARKET_HOMEPAGE_V2
import com.faire.proto.data.LayoutElement.DisplayPage.HOMEPAGE
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.ViewLayout
import com.faire.proto.layout.LayoutRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class RealHomepageLayoutFetcher @Inject internal constructor(
    private val homepageLayoutCompiler: HomepageLayoutCompiler,
    private val marketsHomepageLayoutCompiler: MarketsHomepageLayoutCompiler,
) : HomepageLayoutFetcher {

    override fun getSDUIPage(
        identifier: String,
        secondaryIdentifier: String?,
        defaultContainerTileLimit: Int?,
        enableSyncRegenerate: Boolean,
        displayPage: LayoutElement.DisplayPage,
        paginationData: RequestPaginationData?,
        retailer: LayoutRetailer?,
        returnRetrievalAndRankingDebugInfo: Boolean,
    ): ViewLayout {
        validateHomepagePaginationData(paginationData)

        val response = getLayoutCompiler(displayPage).getSDUIPage(
            request = HomepageLayoutRequest(returnRetrievalAndRankingDebugInfo = returnRetrievalAndRankingDebugInfo),
            identifier = identifier,
            secondaryIdentifier = secondaryIdentifier,
            defaultContainerTileLimit = defaultContainerTileLimit,
            enableSyncRegenerate = enableSyncRegenerate,
        )

        return response
    }

    private fun getLayoutCompiler(displayPage: LayoutElement.DisplayPage): LayoutCompiler<HomepageLayoutRequest> {
        @Suppress("ElseCaseInsteadOfExhaustiveWhen")
        return when (displayPage) {
            HOMEPAGE -> homepageLayoutCompiler
            FAIRE_MARKET_HOMEPAGE_V2 -> marketsHomepageLayoutCompiler
            else -> throw IllegalArgumentException("Unsupported display page: $displayPage")
        }
    }

    private fun validateHomepagePaginationData(paginationData: RequestPaginationData?) {
        // No pagination allowed at this point
        require(paginationData == null)
    }
}
