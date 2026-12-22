package com.faire.layout.brand_page.producers

import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.layout.CoreLayoutSetting.BRAND_PAGE_GRID_SDUI_ENABLED_260706
import com.faire.layout.ProductTileServiceResults
import com.faire.layout.brand_page.BrandPageGridTileComponentsBuilder
import com.faire.layout.brand_page.NewArrivalsWindowsDecision
import com.faire.layout.brand_page.producers.qualifiers.FilterKeys
import com.faire.layout.brand_page.producers.qualifiers.ImageCarouselEnabled
import com.faire.layout.brand_page.producers.qualifiers.PageNumber
import com.faire.layout.brand_page.producers.qualifiers.PageSize
import com.faire.layout.brand_page.producers.qualifiers.RequestId
import com.faire.layout.brand_page.producers.qualifiers.SearchQuery
import com.faire.layout.product_page.BrandPageSearchContextFactory
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import com.faire.proto.data.GetBrandPageSDUIRefinementsRequest
import com.faire.search.SearchBrandProductsClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductTileComponentsProducer @Inject constructor(
    private val brandPageGridTileComponentsBuilder: BrandPageGridTileComponentsBuilder,
) : Producer {
    @Produces
    fun produces(
        productTileResults: ProductTileServiceResults,
        searchResponse: SearchBrandProductsClient.SearchBrandProductResponse,
        @ImageCarouselEnabled isImageCarouselEnabled: Boolean,
        @PageNumber pageNumber: Long,
        @PageSize pageSize: Long,
        requestInformation: RequestInformation,
        sessionData: SessionData,
        urlFactory: UrlFactory,
        @RequestId requestId: String,
        surface: GetBrandPageSDUIFilteredComponentsRequest.Surface?,
        clientSize: GetBrandPageSDUIRefinementsRequest.ClientSize?,
        newArrivalsWindows: NewArrivalsWindowsDecision,
        @SearchQuery query: String?,
        @FilterKeys filterKeys: List<String>,
    ): List<Component> {
        return brandPageGridTileComponentsBuilder.buildTiles(
            leanProductTiles = productTileResults.productTiles,
            brandsByToken = productTileResults.brands.mapKeys { it.key.toToken<BRAND>() },
            settingsToAssignOnFirstProductView = searchResponse.settingsToAssignOnGridView +
                BRAND_PAGE_GRID_SDUI_ENABLED_260706.name +
                newArrivalsWindows.settingsToAssignOnView,
            isImageCarouselEnabled = isImageCarouselEnabled,
            pageNumber = pageNumber,
            pageSize = pageSize,
            requestInformation = requestInformation,
            sessionData = sessionData,
            urlFactory = urlFactory,
            requestId = requestId,
            surface = surface,
            clientSize = clientSize,
            impressionPath = null,
            brandPageSearchContext = BrandPageSearchContextFactory.fromBrandSearchParams(
                brandSearchQuery = query?.takeIf { it.isNotBlank() },
                brandSearchFilters = filterKeys,
            ),
        )
    }
}
