package com.faire.layout.brand_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.ProductTileServiceResults
import com.faire.layout.brand_page.BrandPageGridFilteredComponentsComposer
import com.faire.layout.brand_page.BrandPageGridPageTemplates
import com.faire.layout.brand_page.BrandPagePageFetchModeResolver
import com.faire.layout.brand_page.producers.NavCarouselProducer.NavCarousel
import com.faire.layout.brand_page.producers.RenderedGridTilesProducer.RenderedGridTiles
import com.faire.layout.brand_page.producers.qualifiers.FilterKeys
import com.faire.layout.brand_page.producers.qualifiers.InfiniteScrollEnabled
import com.faire.layout.brand_page.producers.qualifiers.PageNumber
import com.faire.layout.brand_page.producers.qualifiers.PageSize
import com.faire.layout.brand_page.producers.qualifiers.RequestId
import com.faire.layout.brand_page.producers.qualifiers.SearchQuery
import com.faire.layout.general_components.HeaderCommunityComponentResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUITextSiblingDualWriter
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.Component
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest.Surface
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsResponse
import com.faire.proto.data.LeanProductTile
import com.faire.search.SearchBrandProductsClient
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutAssemblyProducer @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val headerCommunityComponentResolver: HeaderCommunityComponentResolver,
    private val settings: Settings,
    private val sduiTextSiblingDualWriter: SDUITextSiblingDualWriter,
) : Producer {
    @Produces
    fun produces(
        tileComponents: List<Component>,
        renderedGridTiles: RenderedGridTiles,
        productTileResults: ProductTileServiceResults,
        searchResponse: SearchBrandProductsClient.SearchBrandProductResponse,
        pageTemplates: BrandPageGridPageTemplates,
        @PageNumber pageNumber: Long,
        @PageSize pageSize: Long,
        @RequestId requestId: String,
        @FilterKeys filterKeys: List<String>,
        @SearchQuery query: String?,
        requestInformation: RequestInformation,
        sessionData: SessionData,
        surface: Surface?,
        brandToken: Token<BRAND>,
        @BrandPageResultsHeader resultsHeader: Component?,
        navCarouselResult: Result<NavCarousel>,
        @InfiniteScrollEnabled isInfiniteScrollEnabled: Boolean,
    ): BrandPageGridFilteredComponentsBundle {
        val response = BrandPageGridFilteredComponentsComposer.compose(
            pageTemplates = pageTemplates,
            pageNumber = pageNumber,
            tileComponents = tileComponents,
            paginationData = searchResponse.paginationData.toPaginationData(),
            requestId = requestId,
            filterKeys = filterKeys,
            productTokens = renderedGridTiles.renderedProductTokens,
            isGridImmersionEnabled = RetailerSessionData.fromSessionData(sessionData)
                ?.let { settings.get(it, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103) }
                ?: false,
            retrievalDebugInfoQueries = searchResponse.retrievalAndRankingDebugInfo
                ?.retrievalDebugInfo
                ?.queries
                .orEmpty(),
            query = query,
            stringTranslator = stringTranslator,
            useHeaderCommunityComponent = searchResponse.paginationData.totalResults == 0L &&
                headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(sessionData),
            resultsHeader = resultsHeader,
            navCarousel = navCarouselResult.getOrNull()?.component,
            pageFetchMode = BrandPagePageFetchModeResolver.resolve(
                isIosApp = requestInformation.isIosApp,
                isAndroidApp = requestInformation.isAndroidApp,
                surface = surface,
                brandToken = brandToken,
                isInfiniteScrollEnabled = isInfiniteScrollEnabled,
            ),
            sduiTextSiblingDualWriter = sduiTextSiblingDualWriter,
        )

        return BrandPageGridFilteredComponentsBundle(
            response = response,
            cachedRequestId = searchResponse.cachedRequestId,
            renderedTiles = renderedGridTiles.renderedTiles,
            brandsByToken = productTileResults.brands,
            pageSize = pageSize,
        )
    }

    data class BrandPageGridFilteredComponentsBundle(
        val response: GetBrandPageSDUIFilteredComponentsResponse,
        val cachedRequestId: String?,
        val renderedTiles: List<LeanProductTile>,
        val brandsByToken: Map<String, LeanProductTile.Brand>,
        val pageSize: Long,
    )
}
