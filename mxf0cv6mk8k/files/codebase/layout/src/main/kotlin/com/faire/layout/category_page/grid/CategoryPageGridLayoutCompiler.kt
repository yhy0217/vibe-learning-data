package com.faire.layout.category_page.grid

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.CoreLayoutSetting.APP_SMALL_BRAND_TILES_MIGRATION_261022
import com.faire.layout.LayoutSectionEnums.ComponentWidths
import com.faire.layout.LayoutSectionEnums.ComponentWidths.FULL_WIDTH
import com.faire.layout.LayoutSectionEnums.ComponentWidths.ONE_FIFTH
import com.faire.layout.LayoutSectionEnums.ComponentWidths.ONE_HALF
import com.faire.layout.LayoutSectionEnums.ComponentWidths.ONE_QUARTER
import com.faire.layout.LayoutSectionEnums.ComponentWidths.ONE_SIXTH
import com.faire.layout.ResponsiveValue
import com.faire.layout.page_template.CatNavPageResolver
import com.faire.layout.page_template.FaireSourceShopPageSizeResolver
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.page_template.ComponentGroupDisplayConfig
import com.faire.layout_compiler.page_template.FlowSectionBuilder
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.layout_compiler.page_template.RecommenderSource
import com.faire.layout_compiler.page_template.display
import com.faire.layout_compiler.page_template.pageTemplate
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.LayoutElement.DisplayPage.CATEGORY_PAGE
import com.faire.proto.data.Spacing
import com.faire.scope.LegacyRenderingConfig
import com.faire.settings.Settings
import com.faire.settings.definitions.TypedFeatureSetting
import com.squareup.wire.Message
import kotlin.reflect.KClass
import kotlin.reflect.safeCast

private const val TAXONOMY_PAGE_SIZE = 60
private const val MOBILE_APP_PAGE_SIZE = 10

private val HIDDEN_ON_VIEWPORT = display(count = 0, width = FULL_WIDTH)

private val EMPTY_STATE_DISPLAY_CONFIGS = ResponsiveValue.uniform(display(count = 1, width = FULL_WIDTH))

private val HIDDEN_DISPLAY_CONFIGS = ResponsiveValue.uniform(HIDDEN_ON_VIEWPORT)

/**
 * Compiles the CatNav category grid served by `/api/v3/layout/filtered-components`. [CatNavProductGridLayoutCompiler]
 * compiles product categories and [CatNavBrandGridLayoutCompiler] compiles brand categories. Each compiles with the
 * legacy catnav search request for its kind of category, which is the request its impressions record.
 */
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal abstract class CategoryPageGridLayoutCompiler<REQUEST : Message<REQUEST, *>>(
    private val settings: Settings,
    private val impressionPathResolver: CategoryPageGridImpressionPathResolver,
    private val recommenderSource: CategoryPageGridRecommenderSource,
    private val isBrandGrid: Boolean,
    private val requestClass: KClass<REQUEST>,
    private val navigationPath: (REQUEST) -> String?,
) : LayoutCompiler<REQUEST>(
    displayPage = CATEGORY_PAGE,
    displayPageType = DisplayPageType.CATEGORY_PAGE,
    badgeRenderingConfig = { LegacyRenderingConfig.DISCOVER },
    viewInstanceIdentifier = { request -> request?.let(navigationPath) },
    regenerateSyncIfEmpty = false,
) {
    fun getPageSize(
        categoryPathIdentifier: String,
        isMobileApp: Boolean,
        sessionData: SessionData?,
    ): Int = resolveGrid(categoryPathIdentifier, isMobileApp, sessionData).pageSize

    override fun getImpressionBasePath(context: LayoutCompilerContext): String? {
        val categoryPathIdentifier = categoryPathIdentifier(context) ?: return null
        return impressionPathResolver.resolve(categoryPathIdentifier = categoryPathIdentifier, isBrandBased = isBrandGrid)
    }

    override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate {
        val gridTileDisplayConfigs = resolveGrid(
            categoryPathIdentifier = categoryPathIdentifier(context),
            isMobileApp = context.requestInformation.isMobileApp,
            sessionData = context.sessionData,
        ).tileDisplayConfigs
        val isGridImmersionEnabled = isSettingEnabled(context.sessionData, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103)
        val isAppLaterPage = context.requestInformation.isMobileApp && (context.pageNumber ?: 1) > 1
        val emptyGridDisplayConfigs = if (isAppLaterPage) HIDDEN_DISPLAY_CONFIGS else EMPTY_STATE_DISPLAY_CONFIGS

        return pageTemplate(recommenderSource) { recs, _ ->
            flowSection(isRequiredForInteractivity = true) {
                rowSpacing = ResponsiveValue.uniform(Spacing.XS).takeIf { isBrandGrid }
                columnSpacing = ResponsiveValue.uniform(Spacing.XXS).takeIf { isGridImmersionEnabled }
                addComponentGroup(recs.grid, gridTileDisplayConfigs)
                addComponentGroup(recs.emptyGrid, emptyGridDisplayConfigs)
            }
        }
    }

    private fun categoryPathIdentifier(context: LayoutCompilerContext): String? =
        requestClass.safeCast(context.request)?.let(navigationPath)

    private fun resolveGrid(
        categoryPathIdentifier: String?,
        isMobileApp: Boolean,
        sessionData: SessionData?,
    ): CategoryPageGrid {
        return when {
            CatNavPageResolver.isReorderHubPath(categoryPathIdentifier) -> CategoryPageGrid.TAXONOMY
            isMobileApp && isBrandGrid && isSettingEnabled(sessionData, APP_SMALL_BRAND_TILES_MIGRATION_261022) ->
                CategoryPageGrid.MOBILE_APP
            isMobileApp && isBrandGrid -> CategoryPageGrid.MOBILE_APP_BRAND_FIRST
            isMobileApp -> CategoryPageGrid.MOBILE_APP
            CatNavPageResolver.isFaireSourceHubPath(categoryPathIdentifier) -> CategoryPageGrid.FAIRE_SOURCE
            else -> CategoryPageGrid.TAXONOMY
        }
    }

    private fun isSettingEnabled(
        sessionData: SessionData?,
        setting: TypedFeatureSetting<Boolean, RetailerSessionData>,
    ): Boolean {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return false
        return settings.get(retailerSessionData, setting)
    }

    private fun FlowSectionBuilder.addComponentGroup(
        source: RecommenderSource.Source,
        displayConfigs: ResponsiveValue<ComponentGroupDisplayConfig>,
    ) {
        componentGroup(source) {
            responsive(
                mobileAndAbove = displayConfigs.mobileAndAbove,
                tabletAndAbove = displayConfigs.tabletAndAbove,
                desktopAndAbove = displayConfigs.desktopAndAbove,
                xLargeAndAbove = displayConfigs.xLargeAndAbove,
            )
        }
    }
}

private enum class CategoryPageGrid(
    val pageSize: Int,
    mobileAndAbove: ComponentWidths,
    tabletAndAbove: ComponentWidths,
    desktopAndAbove: ComponentWidths?,
    xLargeAndAbove: ComponentWidths?,
) {
    TAXONOMY(
        pageSize = TAXONOMY_PAGE_SIZE,
        mobileAndAbove = ONE_HALF,
        tabletAndAbove = ONE_QUARTER,
        desktopAndAbove = ONE_FIFTH,
        xLargeAndAbove = ONE_SIXTH,
    ),
    FAIRE_SOURCE(
        pageSize = FaireSourceShopPageSizeResolver.CONTROL_PAGE_SIZE,
        mobileAndAbove = ONE_HALF,
        tabletAndAbove = ONE_QUARTER,
        desktopAndAbove = ONE_QUARTER,
        xLargeAndAbove = ONE_QUARTER,
    ),
    MOBILE_APP(
        pageSize = MOBILE_APP_PAGE_SIZE,
        mobileAndAbove = ONE_HALF,
        tabletAndAbove = ONE_FIFTH,
        desktopAndAbove = null,
        xLargeAndAbove = null,
    ),
    MOBILE_APP_BRAND_FIRST(
        pageSize = MOBILE_APP_PAGE_SIZE,
        mobileAndAbove = FULL_WIDTH,
        tabletAndAbove = FULL_WIDTH,
        desktopAndAbove = null,
        xLargeAndAbove = null,
    ),
    ;

    val tileDisplayConfigs: ResponsiveValue<ComponentGroupDisplayConfig> = ResponsiveValue.responsive(
        mobileAndAbove = display(count = pageSize, width = mobileAndAbove),
        tabletAndAbove = display(count = pageSize, width = tabletAndAbove),
        desktopAndAbove = desktopAndAbove?.let { display(count = pageSize, width = it) } ?: HIDDEN_ON_VIEWPORT,
        xLargeAndAbove = xLargeAndAbove?.let { display(count = pageSize, width = it) } ?: HIDDEN_ON_VIEWPORT,
    )
}
