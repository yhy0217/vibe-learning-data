package com.faire.layout.brand_page

import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.LayoutSectionEnums.ComponentWidths
import com.faire.layout.LayoutSectionEnums.ComponentWidths.FULL_WIDTH
import com.faire.layout.LayoutSectionEnums.ComponentWidths.ONE_FIFTH
import com.faire.layout.LayoutSectionEnums.ComponentWidths.ONE_HALF
import com.faire.layout.LayoutSectionEnums.ComponentWidths.ONE_QUARTER
import com.faire.layout.LayoutSectionEnums.ComponentWidths.ONE_SIXTH
import com.faire.layout.ResponsiveValue
import com.faire.layout.brand_page.BrandPageGridImpressionPath.FILTERED_COMPONENTS
import com.faire.layout.brand_page.producers.BrandPageGridPageSizeResolver
import com.faire.layout.brand_page.producers.BrandPageGridPageTemplatesResolver
import com.faire.layout.general_components.HeaderCommunityComponentResolver
import com.faire.layout.products.ProductListingGridStyleResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUITextSiblingDualWriter
import com.faire.layout_compiler.ComponentRecommender
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.page_template.FlowSectionBuilder
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.layout_compiler.page_template.RecommenderSource
import com.faire.layout_compiler.page_template.display
import com.faire.layout_compiler.page_template.pageTemplate
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.Component
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsResponse
import com.faire.proto.data.LayoutElement.DisplayPage
import com.faire.proto.data.LayoutElement.Platform
import com.faire.proto.data.PaginationData
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.scope.LegacyRenderingConfig
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import kotlin.reflect.KClass

@Singleton
@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageFeedLayoutCompiler @Inject constructor(
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val layoutCompilerContextProvider: ActionScoped<LayoutCompilerContext>,
    private val pageTemplatesResolver: BrandPageGridPageTemplatesResolver,
    private val stringTranslator: StringTranslator,
    private val headerCommunityComponentResolver: HeaderCommunityComponentResolver,
    private val settings: Settings,
    private val sduiTextSiblingDualWriter: SDUITextSiblingDualWriter,
) : LayoutCompiler<GetBrandPageSDUIFilteredComponentsRequest>(
    displayPage = DisplayPage.BRAND_PAGE,
    displayPageType = DisplayPageType.BRAND_DETAILS_PAGE,
    viewInstanceIdentifier = { it?.brandToken },
    badgeRenderingConfig = { LegacyRenderingConfig.DISCOVER },
    regenerateSyncIfEmpty = false,
),
    BrandPageCarouselPresentation {
    override val extraCarouselTilesPerSlideAboveMobile: Int = BrandPageFeedCarouselSlotStyle.EXTRA_TILES_PER_SLIDE

    override val renderFaireSourceAsInlineCarousel: Boolean = true

    override fun decorateRecommenderComponents(
        context: LayoutCompilerContext,
        recommenderClass: KClass<out ComponentRecommender<*, *>>,
        components: List<Component>,
    ): List<Component> {
        if (!BrandPageFeedRecommenderSource.isCarouselSlotRecommender(recommenderClass)) {
            return components
        }
        return BrandPageFeedCarouselSlotStyle.wrap(
            context = context,
            isGridImmersionEnabled = isGridImmersionEnabled(context),
            components = components,
        )
    }

    override fun getImpressionBasePath(context: LayoutCompilerContext): String = FILTERED_COMPONENTS

    override fun setAdditionalContext(
        context: LayoutCompilerContext,
        request: GetBrandPageSDUIFilteredComponentsRequest?,
    ): LayoutCompilerContext {
        val brandToken = context.identifier!!.toToken<BRAND>()
        val brand = layoutEntitiesProvider.getLayoutBrands(listOf(brandToken)).firstOrNull()
        requireNotNull(brand) { "No Brand found with token of $brandToken" }
        val withBrand = context.setLayoutBrand(brand)
        val pageSize = context.pageSize ?: return withBrand
        return withBrand.setDefaultContainerTileLimit(cappedPageSize(pageSize.toLong()))
    }

    override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate {
        val catalogTotal = context.catalogTotalResults
            ?: error("Brand page feed placement requires catalog total from search")
        val isMobileApp = context.platform == Platform.APP
        val isGridImmersionEnabled = isGridImmersionEnabled(context)
        val pageNumber = context.pageNumber ?: 1
        val pageSize = cappedPageSize(context.pageSize?.toLong())
        val isFourColumnTablet = pageTemplatesResolver.resolve(
            sessionData = context.sessionData,
            requestInformation = context.requestInformation,
        ).isFourColumnTablet
        val tileWidths = ResponsiveValue.responsive(
            mobileAndAbove = ONE_HALF,
            tabletAndAbove = if (isFourColumnTablet) ONE_QUARTER else ONE_FIFTH,
            desktopAndAbove = ONE_FIFTH,
            xLargeAndAbove = ONE_SIXTH,
        )

        return pageTemplate(BrandPageFeedRecommenderSource) { recs, components ->
            val carouselSlots = if (components.hasRegisteredSources()) {
                recs.carouselSlots.filter { components[it].isNotEmpty() }
            } else {
                recs.carouselSlots
            }
            val plan = BrandPageFeedPlacement.plan(
                catalogTotal = catalogTotal,
                pageNumber = pageNumber,
                pageSize = pageSize,
                slotCount = carouselSlots.size,
                tabletColumns = if (isFourColumnTablet) {
                    BrandPageFeedPlacement.FOUR_COLUMN_TABLET_COLUMNS
                } else {
                    BrandPageFeedPlacement.TABLET_COLUMNS
                },
            )
            flowSection(isRequiredForInteractivity = true, style = SectionStyle()) {
                rowSpacing = ProductListingGridStyleResolver.rowSpacing(isGridImmersionEnabled)
                    .toResponsiveValue()
                columnSpacing = ProductListingGridStyleResolver.columnSpacing(isGridImmersionEnabled)
                    .toResponsiveValue()
                componentGroup(recs.navCarousel) {
                    responsive(
                        mobileAndAbove = display(count = 1, width = FULL_WIDTH),
                        tabletAndAbove = display(count = 1, width = FULL_WIDTH),
                        desktopAndAbove = display(count = 1, width = FULL_WIDTH),
                        xLargeAndAbove = display(count = 1, width = FULL_WIDTH),
                    )
                }
                componentGroup(recs.resultsHeader) {
                    responsive(
                        mobileAndAbove = display(count = 1, width = FULL_WIDTH),
                        tabletAndAbove = display(count = 1, width = FULL_WIDTH),
                        desktopAndAbove = display(count = 1, width = FULL_WIDTH),
                        xLargeAndAbove = display(count = 1, width = FULL_WIDTH),
                    )
                }
                for ((index, source) in carouselSlots.withIndex()) {
                    addGridGroup(
                        section = this,
                        source = recs.grid,
                        counts = plan.tileCount(index),
                        widths = tileWidths,
                    )
                    addCarouselGroup(
                        section = this,
                        source = source,
                        counts = plan.carouselCountOnPage(pageNumber, index),
                        componentsPerCarousel = BrandPageFeedCarouselSlotStyle.componentsPerCarouselSlot(
                            recommenderCount = source.recommenders.size,
                            isMobileApp = isMobileApp,
                        ),
                    )
                }
                addGridGroup(
                    section = this,
                    source = recs.grid,
                    counts = plan.tileCount(carouselSlots.size),
                    widths = tileWidths,
                )
            }
        }
    }

    fun getBrandPageFilteredComponents(
        request: GetBrandPageSDUIFilteredComponentsRequest,
        pageNumber: Int,
        pageSize: Int,
        requestId: String,
    ): GetBrandPageSDUIFilteredComponentsResponse {
        val coercedPageSize = cappedPageSize(pageSize.toLong())
        val fpsResponse = getSDUIFilteredComponents(
            identifier = request.brandToken!!,
            request = request,
            pageNumber = pageNumber,
            pageSize = coercedPageSize,
            totalResults = 0,
            requestId = requestId,
        )
        val context = layoutCompilerContextProvider.get()
        val paginationData = PaginationData(
            pageNumber = context.catalogPageNumber ?: pageNumber.toLong(),
            pageSize = context.catalogPageSize ?: coercedPageSize.toLong(),
            pageCount = context.catalogPageCount ?: 0L,
            totalResults = context.catalogTotalResults ?: 0L,
        )
        val totalResults = paginationData.totalResults ?: 0L
        val pageTemplates = pageTemplatesResolver.resolve(
            sessionData = context.sessionData,
            requestInformation = context.requestInformation,
        )
        val tileComponents = fpsResponse.layoutComponents?.components.orEmpty()
        val productTokens = tileComponents.mapNotNull {
            it.tileWrapperComponent?.tile?.loggingData?.instanceIdentifier
        }
        val brandToken = request.brandToken!!.toToken<BRAND>()
        val pageFetchMode = BrandPagePageFetchModeResolver.resolve(
            isIosApp = context.requestInformation.isIosApp,
            isAndroidApp = context.requestInformation.isAndroidApp,
            surface = request.surface,
            brandToken = brandToken,
            isInfiniteScrollEnabled = true,
        )
        val hasResults = totalResults != 0L

        return BrandPageGridFilteredComponentsComposer.composeFeed(
            feedLayoutComponents = BrandPageFeedCarouselSlotStyle.collapseStackedDividers(fpsResponse.layoutComponents),
            pageTemplates = pageTemplates,
            pageNumber = pageNumber.toLong(),
            paginationData = paginationData,
            requestId = requestId,
            filterKeys = request.filterKeys,
            productTokens = if (hasResults) productTokens else listOf(),
            retrievalDebugInfoQueries = fpsResponse.retrievalDebugInfoQueries,
            query = request.query,
            stringTranslator = stringTranslator,
            useHeaderCommunityComponent = !hasResults &&
                headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(context.sessionData),
            isGridImmersionEnabled = isGridImmersionEnabled(context),
            pageFetchMode = pageFetchMode,
            sduiTextSiblingDualWriter = sduiTextSiblingDualWriter,
        )
    }

    private fun isGridImmersionEnabled(context: LayoutCompilerContext): Boolean {
        return RetailerSessionData.fromSessionData(context.sessionData)
            ?.let { settings.get(it, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103) }
            ?: false
    }

    private fun cappedPageSize(requestedPageSize: Long?): Int {
        return BrandPageGridPageSizeResolver.resolve(
            requestedPageSize = requestedPageSize,
            maxPageSize = BrandPageGridPageTemplates.PAGE_SIZE.toLong(),
        ).toInt()
    }

    private fun addGridGroup(
        section: FlowSectionBuilder,
        source: RecommenderSource.Source,
        counts: ResponsiveValue<Int>,
        widths: ResponsiveValue<ComponentWidths>,
    ) {
        section.componentGroup(source) {
            responsive(
                mobileAndAbove = display(count = counts.mobileAndAbove, width = widths.mobileAndAbove),
                tabletAndAbove = display(count = counts.tabletAndAbove, width = widths.tabletAndAbove),
                desktopAndAbove = display(count = counts.desktopAndAbove, width = widths.desktopAndAbove),
                xLargeAndAbove = display(count = counts.xLargeAndAbove, width = widths.xLargeAndAbove),
            )
        }
    }

    private fun addCarouselGroup(
        section: FlowSectionBuilder,
        source: RecommenderSource.Source,
        counts: ResponsiveValue<Int>,
        componentsPerCarousel: ResponsiveValue<Int>,
    ) {
        section.componentGroup(source) {
            responsive(
                mobileAndAbove = display(
                    count = counts.mobileAndAbove * componentsPerCarousel.mobileAndAbove,
                    width = FULL_WIDTH,
                ),
                tabletAndAbove = display(
                    count = counts.tabletAndAbove * componentsPerCarousel.tabletAndAbove,
                    width = FULL_WIDTH,
                ),
                desktopAndAbove = display(
                    count = counts.desktopAndAbove * componentsPerCarousel.desktopAndAbove,
                    width = FULL_WIDTH,
                ),
                xLargeAndAbove = display(
                    count = counts.xLargeAndAbove * componentsPerCarousel.xLargeAndAbove,
                    width = FULL_WIDTH,
                ),
            )
        }
    }
}

private fun ResponsiveSpacing.toResponsiveValue(): ResponsiveValue<Spacing> {
    val mobile = requireNotNull(mobileAndAbove)
    val tablet = tabletAndAbove ?: mobile
    val desktop = desktopAndAbove ?: tablet
    return ResponsiveValue.responsive(
        mobileAndAbove = mobile,
        tabletAndAbove = tablet,
        desktopAndAbove = desktop,
        xLargeAndAbove = desktop,
    )
}
