package com.faire.layout.category_page.grid

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.events.ImpressionsRecorder
import com.faire.layout.BrandForEnrichment
import com.faire.layout.CoreLayoutSetting.APP_SMALL_BRAND_TILES_MIGRATION_261022
import com.faire.layout.OnClickEventNames
import com.faire.layout.page_template.CatNavPageResolver
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUIBrandTileFactory
import com.faire.layout.server_driven_ui_page_composers.CategoryPageTileLoggingEvents
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithBrandTiles
import com.faire.layout_compiler.TileBatch
import com.faire.producers.api.Produces
import com.faire.proto.data.Action
import com.faire.proto.data.Component
import com.faire.proto.data.Image
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.Tile
import com.faire.search.BrandsCatNavClient
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CategoryPageBrandGridProducerRecommender @Inject constructor(
    private val settings: Settings,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val sduiNavigationLinkResolver: SDUINavigationLinkResolver,
    private val impressionPathResolver: CategoryPageGridImpressionPathResolver,
) : ComponentProducerRecommender<CategoryPageBrandGridData>() {
    override val config = RecommenderConfig(
        minTileOverride = 1,
        filterContent = false,
    )

    @Produces
    fun produces(
        context: LayoutCompilerContext,
        searchInput: CategoryPageCatNavSearchInput?,
        brandsCatNavResponse: BrandsCatNavClient.BrandsCatNavResponse?,
    ): RecommenderData? {
        return produced(context) {
            if (searchInput == null) return@produced null
            val searchResponse = brandsCatNavResponse?.takeIf { it.brandTokens.isNotEmpty() }
                ?: return@produced null

            val impressionIdByBrandToken = searchResponse.brandTokenAndImpressionIds
                .associate { it.brandToken to it.impressionId }
            CategoryPageBrandGridData(
                recoveryKeys = searchResponse.brandTokens.map { brandToken ->
                    BrandForEnrichment(token = brandToken, impressionId = impressionIdByBrandToken[brandToken])
                },
                productImagesByBrandToken = searchResponse.brandProductImages,
                searchInput = searchInput,
                requestId = searchResponse.requestId ?: ImpressionsRecorder.generateRequestId(),
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: CategoryPageBrandGridData,
        batch: TileBatch,
    ): List<Component> {
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return listOf()
        val isMobileApp = context.requestInformation.isMobileApp
        val brandTileVariant = if (
            isMobileApp && settings.get(retailerSessionData, APP_SMALL_BRAND_TILES_MIGRATION_261022)
        ) {
            Tile.SduiBrandTileVariant.DEFAULT_BRAND_TILE
        } else {
            Tile.SduiBrandTileVariant.LARGE_BRAND_TILE
        }
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        val categoryPathIdentifier = data.searchInput.categoryPathIdentifier
        val impressionPath = impressionPathResolver.resolve(
            categoryPathIdentifier = categoryPathIdentifier,
            isBrandBased = data.searchInput.isBrandBased,
        )
        val gridViewSettingNames = CategoryPageGridTileWrapperFactory.gridViewSettingNames(
            searchSettingNames = listOf(),
            assignCondensedMobileTiles = false,
            assignCatNavRedesign = CatNavPageResolver.isEligibleForCatNavRedesign(
                categoryPathIdentifier = categoryPathIdentifier,
                navigationTree = context.navigationTree,
                requestInformation = context.requestInformation,
            ),
        )

        val enrichedTilesByToken = data.recoverBrandTiles(batch)
        val brandTiles = data.effectiveBrandTokens(context).mapNotNull { brandToken ->
            enrichedTilesByToken[brandToken]?.let { brandToken to it.brandTile }
        }

        return brandTiles.mapIndexedNotNull { index, (brandToken, brandTile) ->
            val tile = SDUIBrandTileFactory.buildBrandTile(
                brandTile = brandTile,
                tilePosition = index + 1,
                isMobileApp = isMobileApp,
                urlFactory = urlFactory,
                navigationResolver = sduiNavigationLinkResolver,
                brandTileVariant = brandTileVariant,
                onClick = listOf(legacyBrandTileClickEvent(categoryPathIdentifier, data.requestId, brandToken)),
                requestId = data.requestId,
            ) ?: return@mapIndexedNotNull null

            CategoryPageGridTileWrapperFactory.buildComponent(
                tile = tile,
                instanceToken = brandToken.id,
                tileIndex = index,
                componentName = OnClickEventNames.CATEGORY_BRAND_RESULTS_BRANDS,
                batchViewEventName = CategoryPageTileLoggingEvents.BRANDS_BATCH_VIEW,
                requestId = data.requestId,
                gridViewSettingNames = gridViewSettingNames,
                impressionPath = impressionPath,
            )
        }
    }

    private fun legacyBrandTileClickEvent(
        categoryPathIdentifier: String,
        requestId: String,
        brandToken: Token<BRAND>,
    ): Action {
        return Action(
            logEvent = LoggingAction(
                eventName = CategoryPageTileLoggingEvents.LEGACY_BRAND_TILE_CLICK,
                parameters = listOf(
                    "${OnClickEventNames.CATEGORY_PAGE_FILTERABLE_BRAND_GRID_LIST}|$categoryPathIdentifier",
                    requestId,
                    brandToken.id,
                ),
            ),
        )
    }
}

internal data class CategoryPageBrandGridData(
    override val recommenderClassName: String? = null,
    override val recoveryKeys: List<BrandForEnrichment>,
    override val productImagesByBrandToken: Map<Token<BRAND>, List<Image>>,
    val searchInput: CategoryPageCatNavSearchInput,
    val requestId: String,
) : RecommenderDataWithBrandTiles {
    override val identifier: String? = null
    override val onClickEventName: String? = OnClickEventNames.CATEGORY_PAGE_FILTERABLE_BRAND_GRID_LIST
    override val type: ComponentType? = ComponentType.BRAND_TILE_GRID
}
