package com.faire.layout.browse.layout_recommenders.retailer_layout_recommenders

import com.faire.browse.algotorial.constants.AlgotorialComponentIdentifier.BROWSE_RECOMMENDED_BRANDS_RECOMMENDER
import com.faire.browse.algotorial.constants.AlgotorialComponentIdentifier.BROWSE_RECOMMENDED_BRANDS_SDUI_RECOMMENDER
import com.faire.category.CategoryPathIdentifiers.SEASONAL_HUB_C1_PATH_IDENTIFIERS
import com.faire.common.toSnakeCase
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.events.ImpressionsRecorder
import com.faire.layout.BrandForEnrichment
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.browse.utils.BrowseComponentTextResolver
import com.faire.layout.browse.utils.BrowseConfigFetcher
import com.faire.layout.recommendations.BrowseRecommendedBrandsRecommendationService
import com.faire.layout.recommendations.sdui.RecommenderBrandCarouselBuilder
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LegacyLayoutElementBuilder
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithBrandTiles
import com.faire.layout_compiler.TileBatch
import com.faire.producers.api.Produces
import com.faire.proto.data.CarouselStyle.FractionalTileWidth
import com.faire.proto.data.CarouselStyle.TileWidth
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement.Placement.BELOW_BREADCRUMB
import com.faire.proto.data.ResponsiveFloat
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Matches [com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentConversionHelper]
 * browse recommended-brands handling: category-page brand carousel without `xLargeAndAbove`.
 */
private val BROWSE_RECOMMENDED_BRANDS_CAROUSEL_STYLE = RecommenderBrandCarouselBuilder.STANDARD_BRAND_CAROUSEL_STYLE.copy(
    tileWidth = TileWidth(
        fractional = FractionalTileWidth(
            responsiveTilesPerSlide = ResponsiveFloat(
                mobileAndAbove = 2f,
                tabletAndAbove = 4f,
                desktopAndAbove = 5f,
            ),
        ),
    ),
)

/**
 * Matches [com.faire.layout.server_driven_ui_converters.components.SDUICarouselComponentConverter]
 * category-page horizontal spacing (`XL` tablet / `XXL` desktop).
 */
private val BROWSE_RECOMMENDED_BRANDS_CONTAINER_STYLE =
    SDUIComponentContainerFactory.ComponentContainerStyleSpec(
        horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
            ResponsiveSpacing(
                tabletAndAbove = Spacing.XL,
                desktopAndAbove = Spacing.XXL,
            ),
        ),
    )

/**
 * Emits the browse recommended-brands carousel as an SDUI [Component] directly, fetching brand
 * tokens via [BrowseRecommendedBrandsRecommendationService].
 *
 * Also serves the LayoutElement-only category-page endpoint (`POST /api/v3/layout/category-page`,
 * which browse-hub pages render through): [convert] wraps an equivalent
 * [com.faire.proto.data.LayoutElement] instead of building the native SDUI component when
 * [LayoutCompilerContext.convertToLegacyLayoutElementComponents] is set, since that endpoint extracts
 * `Component.layoutElement` and would otherwise silently drop this carousel.
 */
@Singleton
@TagProductArea(ProductArea.BROWSE_INFRASTRUCTURE)
internal class BrowseRecommendedBrandsSduiProducerRecommender @Inject constructor(
    private val browseRecommendedBrandsRecommendationService: BrowseRecommendedBrandsRecommendationService,
    private val brandCarouselBuilder: RecommenderBrandCarouselBuilder,
    private val browseConfigFetcher: BrowseConfigFetcher,
    private val layoutElementTranslator: LayoutElementTranslator,
    private val genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
    private val impressionsRecorder: ImpressionsRecorder,
) : ComponentProducerRecommender<BrowseRecommendedBrandsUpdatedData>() {

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            if (RetailerSessionData.fromSessionData(context.sessionData) == null) return@produced null

            val pathIdentifier = context.secondaryIdentifier ?: return@produced null
            if (pathIdentifier in SEASONAL_HUB_C1_PATH_IDENTIFIERS) return@produced null

            val brandTokens = browseRecommendedBrandsRecommendationService.resolveBrandTokens(context)
                ?: return@produced null
            val componentConfiguration = browseConfigFetcher.getComponentConfig(
                retailerToken = context.retailerToken,
                browseIdentifier = pathIdentifier,
                componentIdentifier = BROWSE_RECOMMENDED_BRANDS_SDUI_RECOMMENDER,
            ) ?: return@produced null

            BrowseRecommendedBrandsUpdatedData(
                recommenderClassName = getRecommenderClassName(),
                onClickEventName = componentConfiguration.onClickEventName
                    ?: defaultOnClickEventName(pathIdentifier, context),
                recoveryKeys = brandTokens.map { BrandForEnrichment(token = it) },
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: BrowseRecommendedBrandsUpdatedData,
        batch: TileBatch,
    ): List<Component> {
        val componentName = data.onClickEventName ?: return listOf()
        val title = resolveMainText(context)
        // The plain LayoutElement endpoint (POST /api/v3/layout/category-page) extracts
        // Component.layoutElement and drops any Component without one. Serve that endpoint by
        // wrapping the equivalent LayoutElement instead of building the native SDUI component.
        if (context.convertToLegacyLayoutElementComponents) {
            return listOf(
                genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
                    layoutElement = LegacyLayoutElementBuilder.buildBrandCarouselElement(
                        context = context,
                        data = data,
                        batch = batch,
                        impressionsRecorder = impressionsRecorder,
                        mainText = title,
                        mainTextColor = BrowseComponentTextResolver.DEFAULT_MAIN_TEXT_COLOR,
                        placement = BELOW_BREADCRUMB,
                        loggingData = ComponentLoggingData(
                            componentContainerDefinition = ComponentContainerDefinitionConverter
                                .getComponentContainerDefinition(componentName),
                        ),
                        categoryPageIdentifier = context.secondaryIdentifier,
                        platform = context.platform,
                        retailerIdentifier = context.retailerToken.id,
                    ),
                    requestId = context.requestId,
                ).toLegacyComponent(),
            )
        }
        return brandCarouselBuilder.buildBrandCarousel(
            context = context,
            data = data,
            batch = batch,
            title = title,
            componentName = componentName,
            componentContainerData = ComponentContainerDefinitionConverter.toComponentContainerData(componentName),
            carouselStyle = BROWSE_RECOMMENDED_BRANDS_CAROUSEL_STYLE,
            componentContainerStyle = BROWSE_RECOMMENDED_BRANDS_CONTAINER_STYLE,
        )
    }

    private fun resolveMainText(context: LayoutCompilerContext): String {
        val pathIdentifier = context.secondaryIdentifier ?: return ""
        val componentConfiguration = browseConfigFetcher.getComponentConfig(
            retailerToken = context.retailerToken,
            browseIdentifier = pathIdentifier,
            componentIdentifier = BROWSE_RECOMMENDED_BRANDS_SDUI_RECOMMENDER,
        ) ?: return ""
        return componentConfiguration.mainTextTranslationString?.let { layoutElementTranslator.get(it) } ?: ""
    }

    private fun defaultOnClickEventName(pathIdentifier: String, context: LayoutCompilerContext): String {
        return listOf(
            BROWSE_RECOMMENDED_BRANDS_RECOMMENDER.toSnakeCase(),
            pathIdentifier,
            context.platform,
        ).joinToString("_").lowercase()
    }
}

data class BrowseRecommendedBrandsUpdatedData(
    override val recommenderClassName: String,
    override val onClickEventName: String?,
    override val recoveryKeys: List<BrandForEnrichment>,
) : RecommenderDataWithBrandTiles {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.SMALL_MAKER_TILE_CAROUSEL
}
