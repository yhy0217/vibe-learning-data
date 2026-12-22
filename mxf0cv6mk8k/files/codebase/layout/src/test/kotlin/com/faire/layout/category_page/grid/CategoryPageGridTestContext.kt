package com.faire.layout.category_page.grid

import com.faire.category.CategoryTree
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.proto.data.BrandTile
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.PaginationData
import com.faire.proto.data.ProductFirstCatNavRequest
import com.faire.proto.data.SearchBrandsCatNavRequest
import com.faire.proto.data.Tile
import com.faire.scope.LegacyRenderingConfig
import com.faire.search.ProductCatNavApiInteractionRecorder
import io.mockk.every
import io.mockk.mockk

internal object GridFixtures {
    const val SEARCH_REQUEST_ID = "search-request-id"
    const val PRODUCT_CATEGORY = "home_decor"
    const val BRAND_CATEGORY = "brands_home_decor"
    const val PAGE_SIZE = 36L
    const val PRODUCT_IMPRESSION_PATH_PREFIX = "/api/search/product-first-cat-nav/category/"
    const val PRODUCT_IMPRESSION_PATH = "$PRODUCT_IMPRESSION_PATH_PREFIX$PRODUCT_CATEGORY"
    const val BRAND_IMPRESSION_PATH = "/api/v2/search/brands/category/$BRAND_CATEGORY"

    val RETAILER_TOKEN = "r_test".toToken<RETAILER>()
    val RETAILER_SESSION_DATA = FakeRetailerSessionData(retailerToken = RETAILER_TOKEN)

    fun impressionPathResolver(): CategoryPageGridImpressionPathResolver {
        val productCatNavApiInteractionRecorder = mockk<ProductCatNavApiInteractionRecorder> {
            every { toEventPathForCatNav(any()) } answers { "$PRODUCT_IMPRESSION_PATH_PREFIX${firstArg<String>()}" }
        }
        return CategoryPageGridImpressionPathResolver(productCatNavApiInteractionRecorder)
    }

    fun searchInput(
        categoryPathIdentifier: String = PRODUCT_CATEGORY,
        filterKeys: List<String> = listOf(),
        pageNumber: Long = 1L,
        isBrandBased: Boolean = false,
    ): CategoryPageCatNavSearchInput {
        return CategoryPageCatNavSearchInput(
            categoryPathIdentifier = categoryPathIdentifier,
            retailerToken = RETAILER_TOKEN,
            filterKeys = filterKeys,
            pageNumber = pageNumber,
            returnDebugInfo = false,
            isBrandBased = isBrandBased,
        )
    }

    fun tileBatch(
        leanProductTilesByImpressionId: Map<String, LeanProductTile> = mapOf(),
        leanProductTileBrands: Map<String, LeanProductTile.Brand> = mapOf(),
        brandTilesByToken: Map<Token<BRAND>, BrandTile> = mapOf(),
    ): TileBatch {
        return TileBatch.build(
            leanProductTilesByImpressionId = leanProductTilesByImpressionId,
            leanProductTileBrands = leanProductTileBrands,
            quickAddProductTilesByToken = mapOf(),
            brandTilesByToken = brandTilesByToken,
            layoutBrandsByToken = mapOf(),
            brandReviewSummaries = mapOf(),
            insightTilesByToken = mapOf(),
            flashSaleTilesByToken = mapOf(),
            categoryTilesMap = mapOf(),
            imageFanTilesMap = mapOf(),
        )
    }
}

internal class CategoryPageGridTestContext(
    isMobileApp: Boolean,
    val navigationPath: String?,
    override val navigationTree: CategoryTree = mockk(),
    override val sessionData: SessionData = GridFixtures.RETAILER_SESSION_DATA,
    pageNumber: Long? = null,
    isBrandGrid: Boolean = false,
) : UnimplementedLayoutCompilerContext() {
    override val requestInformation: RequestInformation = mockk(relaxed = true) {
        every { this@mockk.isMobileApp } returns isMobileApp
    }
    override val badgeRenderingConfig: LegacyRenderingConfig = LegacyRenderingConfig.DISCOVER

    init {
        setPlatform(if (isMobileApp) LayoutElement.Platform.APP else LayoutElement.Platform.WEB)
        setPageNumber(pageNumber?.toInt())
        val paginationData = pageNumber?.let { PaginationData(pageNumber = it) }
        setRequest(
            if (isBrandGrid) {
                SearchBrandsCatNavRequest(navigationPathIdentifier = navigationPath, paginationData = paginationData)
            } else {
                ProductFirstCatNavRequest(category = navigationPath, paginationData = paginationData)
            },
        )
    }
}

internal fun Component.assignedSettingNames(): List<String> = onView.mapNotNull { it.assignSetting?.settingName }

internal fun Component.tile(): Tile = tileWrapperComponent!!.tile!!
