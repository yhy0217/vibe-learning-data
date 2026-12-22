package com.faire.layout.server_driven_ui_page_composers

import com.faire.category.CategoryTree
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.session.SessionDataProvider
import com.faire.enrichment.products.producers.BrowseContext
import com.faire.enrichment.products.producers.RenderingConfigContext
import com.faire.layout.LayoutElementOrSduiComponent
import com.faire.layout.OnClickEventNames
import com.faire.layout.RpcBrand
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.LayoutElementConverter
import com.faire.layout_compiler.brand_tiles.producers.LayoutBrandTileAdapter
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElementData
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutBrandGridComponentFromBrands @Inject constructor(
    private val brandTileAdapter: LayoutBrandTileAdapter,
    private val layoutElementConverter: LayoutElementConverter,
) : BrandGridComponentFromBrands {
    @Inject
    lateinit var sessionDataProvider: SessionDataProvider

    override fun getBrandGridComponent(
        retailerToken: Token<RETAILER>,
        categoryPageIdentifier: String,
        rpcBrands: List<RpcBrand>,
        requestId: String,
        navigationTree: CategoryTree,
        productImagesByBrand: Map<Token<BRAND>, List<Image>>,
        filterKeys: List<String>,
        displayPage: ComponentDisplayPage,
    ): Component? {
        val renderingConfigContext = RenderingConfigContext(
            browseContext = BrowseContext(
                pathIdentifier = categoryPageIdentifier,
                filterKeys = filterKeys,
                isBrandFirstCategory = navigationTree
                    .findCategoryByPathIdentifier(categoryPageIdentifier)
                    ?.isProductBased != true,
            ),
        )
        val brandTiles = brandTileAdapter.toBrandTiles(
            rpcBrands = rpcBrands,
            productImagesByBrand = productImagesByBrand,
            renderingConfigContext = renderingConfigContext,
            displayPage = displayPage,
        )
        val layoutElementData = rpcBrands.mapNotNull { rpcBrand ->
            brandTiles[rpcBrand.token]?.let { tile ->
                LayoutElementData(
                    brandTile = tile,
                )
            }
        }

        val element = LayoutElement(
            retailerIdentifier = retailerToken.id,
            tokens = rpcBrands.map { it.token.id },
            type = LayoutElement.Type.BRAND_TILE_GRID,
            onClickEventName = OnClickEventNames.CATEGORY_PAGE_FILTERABLE_BRAND_GRID_LIST,
            displayPage = LayoutElement.DisplayPage.CATEGORY_PAGE,
            categoryPageIdentifier = categoryPageIdentifier,
            layoutElementData = layoutElementData,
            loggingData = ComponentLoggingData(
                componentContainerDefinition = null, // Will be set higher up the call stack
            ),
        )

        return layoutElementConverter.getFirstOrNullConvertedComponents(
            layoutElementOrSduiComponents = listOf(LayoutElementOrSduiComponent(layoutElement = element)),
            requestId = requestId,
        )
    }
}
