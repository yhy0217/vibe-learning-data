package com.faire.layout.brand_page

import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.events.ImpressionsRecorder
import com.faire.layout.BrandForEnrichment
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.LayoutBrandPageSettings
import com.faire.layout.OnViewEventNames
import com.faire.layout.brand_page.BrandsYouMayLikeRecommendationService.Companion.MIN_BYML_SIMILAR_BRANDS
import com.faire.layout.brand_page.BrandsYouMayLikeRecommendationService.Companion.TITLE_STRING_KEY
import com.faire.layout.brand_page.metrics.BrandPageBymlImmersiveCarouselHiddenMetric
import com.faire.layout.brand_page.metrics.BrandPageBymlImmersiveCarouselHiddenMetric.Labels
import com.faire.layout.brand_page.metrics.BrandPageBymlImmersiveCarouselHiddenMetric.Stage
import com.faire.layout.brand_page.referral_tile.BrandPageReferralTileProducer
import com.faire.layout.brand_page.referral_tile.BrandPageReferralTileResolver
import com.faire.layout.brand_page.referral_tile.BrandPageReferralTileServing
import com.faire.layout.brand_page.referral_tile.BrandPageReferralTileState
import com.faire.layout.brand_page.referral_tile.stateOrNull
import com.faire.layout.recommendations.sdui.RecommenderBrandCarouselBuilder
import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUISpacerComponentFactory
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LegacyLayoutElementBuilder
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithBrandTiles
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.typedRequest
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.BrandPageLayoutRequest
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Placement.BOTTOM
import com.faire.proto.data.LayoutElement.Type.SMALL_MAKER_TILE_CAROUSEL
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.WebClientSize
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.CancellationException

private const val INACTIVE_SEARCH_FAILED_LOG_KEY = "brand-page-byml-inactive-search-failed"

internal object BrandsYouMayLikeInactiveSearchFailureLogger {
    private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.BRAND_PAGE))

    fun warn(failure: Throwable) {
        if (failure is CancellationException) return
        slowLogger.warn(INACTIVE_SEARCH_FAILED_LOG_KEY, failure, { "BYML search for the inactive experiment arm failed" })
    }
}

/**
 * Emits the brand-page "brands you may like" carousel as an SDUI [Component] directly,
 * from the ranked brands [BrandPageBrandsYouMayLikeRecommendationProducer] and
 * [BrandPageBrandsYouMayLikeWithProductsRecommendationProducer] fetch.
 *
 * Also serves the legacy LayoutElement-only brand-page endpoint (`POST /api/v3/layout/brand-page`):
 * [convert] wraps an equivalent [com.faire.proto.data.LayoutElement] instead of building the native
 * SDUI component when [LayoutCompilerContext.convertToLegacyLayoutElementComponents] is set, since
 * that endpoint extracts `Component.layoutElement` and would otherwise silently drop this carousel.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PAGE)
class BrandPageBrandsYouMayLikeSduiRecommender @Inject internal constructor(
    private val brandCarouselBuilder: RecommenderBrandCarouselBuilder,
    private val immersiveBrandTilesBuilder: BrandPageImmersiveBrandTilesBuilder,
    private val genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
    private val impressionsRecorder: ImpressionsRecorder,
    private val stringTranslator: StringTranslator,
    private val brandPageReferralTileResolver: BrandPageReferralTileResolver,
    private val settings: Settings,
) : ComponentProducerRecommender<BrandPageBrandsYouMayLikeUpdatedData>(), BrandPageRecommender {

    /**
     * Combines independent graph nodes, [BrandPageBrandsYouMayLikeRecommendationProducer],
     * [BrandPageBrandsYouMayLikeWithProductsRecommendationProducer] and [BrandPageReferralTileProducer], so both
     * similar-brands searches and the referral tile RPC run in parallel. Display and bucketing are separate. Each arm
     * shows its carousel whenever its own search returns enough brands, with no cross-arm fallback: treatment renders
     * the with-products brands as immersive tiles, control renders the existing search's brands as classic tiles. The
     * experiment assignment on the carousel's view is added only when both searches return enough brands, so retailers
     * who would see nothing in the other arm are not bucketed. A failed search in the arm being shown fails this node,
     * so the recommender failure isolator drops the carousel. A failed search in the other arm is logged and counts as
     * not returning enough brands. Legacy requests stay on the existing search and are never bucketed.
     * A failed referral tile node only drops the tile. Product hydration for the immersive brand tile runs in
     * [BrandPageBrandsYouMayLikeProductsProducer] after the with-products search; a failure there drops the carousel.
     */
    @Produces
    fun produces(
        context: LayoutCompilerContext,
        carouselGate: BrandPageCarouselGate,
        classicRecommendation: Result<BrandPageBrandsYouMayLikeRecommendation>,
        withProductsRecommendation: Result<BrandPageBrandsYouMayLikeWithProductsRecommendation>,
        referralTile: Result<BrandPageReferralTileServing>,
        products: Result<BrandPageBrandsYouMayLikeProducts>,
    ): RecommenderData? = carouselGate.produced(
        recommender = this,
        context = context,
    ) {
        val useImmersiveTile = !context.convertToLegacyLayoutElementComponents &&
            RetailerSessionData.fromSessionData(context.sessionData)?.let {
                settings.get(it, LayoutBrandPageSettings.IMMERSIVE_BRAND_TILE_BYML_XP_261124)
            } ?: false
        val classic = recommendationOrLogFailure(classicRecommendation, isActive = !useImmersiveTile) { it.recommendation }
        val withProducts = recommendationOrLogFailure(
            withProductsRecommendation,
            isActive = useImmersiveTile,
        ) { it.recommendation }
        toUpdatedData(
            recommendation = if (useImmersiveTile) withProducts else classic,
            assignsExperiment = classic != null && withProducts != null,
            referralTile = referralTile,
            products = products,
        )
    }

    private fun <T> recommendationOrLogFailure(
        result: Result<T>,
        isActive: Boolean,
        recommendationOf: (T) -> BrandsYouMayLikeRecommendationService.Recommendation?,
    ): BrandsYouMayLikeRecommendationService.Recommendation? {
        if (isActive) return recommendationOf(result.getOrThrow())
        return result.fold(
            onSuccess = recommendationOf,
            onFailure = { failure ->
                BrandsYouMayLikeInactiveSearchFailureLogger.warn(failure)
                null
            },
        )
    }

    internal fun toUpdatedData(
        recommendation: BrandsYouMayLikeRecommendationService.Recommendation?,
        assignsExperiment: Boolean,
        referralTile: Result<BrandPageReferralTileServing>,
        products: Result<BrandPageBrandsYouMayLikeProducts>,
    ): BrandPageBrandsYouMayLikeUpdatedData? {
        recommendation ?: return null
        return BrandPageBrandsYouMayLikeUpdatedData(
            onClickEventName = recommendation.onClickEventName,
            recoveryKeys = recommendation.brandTokens.map { BrandForEnrichment(token = it) },
            type = ComponentType.SMALL_MAKER_TILE_CAROUSEL,
            assignsExperiment = assignsExperiment,
            referralTile = referralTile.stateOrNull(),
            products = products.getOrThrow(),
        )
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: BrandPageBrandsYouMayLikeUpdatedData,
        batch: TileBatch,
    ): List<Component> {
        val componentName = data.onClickEventName ?: return listOf()
        val title = stringTranslator.get(TITLE_STRING_KEY)
        // The plain LayoutElement endpoint (POST /api/v3/layout/brand-page) extracts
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
                        placement = BOTTOM,
                        type = SMALL_MAKER_TILE_CAROUSEL,
                        loggingData = ComponentLoggingData(
                            componentContainerDefinition = ComponentContainerDefinitionConverter
                                .getComponentContainerDefinition(componentName),
                        ),
                    ),
                    requestId = context.requestId,
                ).toLegacyComponent(),
            )
        }
        val componentContainerData = ComponentContainerDefinitionConverter.toComponentContainerData(componentName)
        val carouselViewActions = listOf(
            Action(
                logEvent = LoggingAction(
                    eventName = OnViewEventNames.LEGACY_LAYOUT_ELEMENT_VIEW,
                ),
            ),
            Action(
                logEvent = LoggingAction(
                    eventName = OnViewEventNames.LEGACY_BRANDS_CAROUSELS_VIEW,
                ),
            ),
        ) + if (data.assignsExperiment) {
            listOf(
                Action(
                    assignSetting = AssignSettingAction(
                        settingName = LayoutBrandPageSettings.IMMERSIVE_BRAND_TILE_BYML_XP_261124.name,
                    ),
                ),
            )
        } else {
            listOf()
        }
        val immersiveTiles = if (data.products.productsByBrand.isEmpty()) {
            null
        } else {
            val minimumSimilarBrands = context.typedRequest<BrandPageLayoutRequest>()?.minimumSimilarBrands
                ?: MIN_BYML_SIMILAR_BRANDS
            immersiveBrandTilesBuilder.buildTiles(context, data, batch)
                .takeIf { it.size >= minimumSimilarBrands }
                ?: return buildAssignmentSpacer(context, componentName, data)
        }
        val carouselStyle = immersiveTiles?.let { BrandPageImmersiveCarouselStyle.styleFor(context) }
        val referralTileInsertion = brandPageReferralTileResolver.insert(
            state = data.referralTile,
            isImmersive = immersiveTiles != null,
        )
        val onView = carouselViewActions + referralTileInsertion.carouselOnView
        fun buildCarousel(viewports: List<WebClientSize>): List<Component> = brandCarouselBuilder.buildBrandCarousel(
            context = context,
            data = data,
            batch = batch,
            title = title,
            componentName = componentName,
            componentContainerData = componentContainerData,
            onView = onView,
            viewports = viewports,
            prebuiltTiles = immersiveTiles,
            carouselStyle = carouselStyle,
        )
        val addFeedExtraTiles = immersiveTiles == null
        val baseVisibleTileCounts = if (carouselStyle != null) {
            BrandPageReferralTileResolver.visibleTileCounts(carouselStyle)
        } else {
            BrandPageReferralTileResolver.BYML_VISIBLE_TILE_COUNTS
        }
        val visibleTileCounts = if (addFeedExtraTiles) {
            baseVisibleTileCounts.map { (viewport, count) ->
                viewport to context.brandPageCarouselPresentation.visibleTileCount(
                    viewport = viewport,
                    visibleTileCount = count,
                )
            }
        } else {
            baseVisibleTileCounts
        }
        val placement = referralTileInsertion.tilePlacement
        val carousel = if (placement == null || context.platform == LayoutElement.Platform.APP) {
            buildCarousel(viewports = listOf())
        } else {
            visibleTileCounts.flatMap { (viewport, visibleTileCount) ->
                buildCarousel(viewports = listOf(viewport)).map { copy ->
                    copy.copy(
                        carouselComponent = copy.carouselComponent?.let { carouselComponent ->
                            SDUICarouselComponentFactory.replaceTiles(
                                carouselComponent = carouselComponent,
                                tiles = placement.place(
                                    brandTiles = carouselComponent.tiles,
                                    viewport = viewport,
                                    visibleTileCount = visibleTileCount,
                                ),
                            )
                        },
                    )
                }
            }
        }
        val widestCopy = carousel.firstOrNull { WebClientSize.XLARGE_DESKTOP in it.viewports } ?: carousel.firstOrNull()
        val tiles = widestCopy?.carouselComponent?.tiles
        if (tiles != null) {
            brandPageReferralTileResolver.recordDecision(
                context = context,
                state = data.referralTile,
                carouselTiles = tiles,
                xLargeVisibleTileCount = visibleTileCounts.toMap().getValue(WebClientSize.XLARGE_DESKTOP),
            )
        }
        return carousel
    }

    private fun buildAssignmentSpacer(
        context: LayoutCompilerContext,
        componentName: String,
        data: BrandPageBrandsYouMayLikeUpdatedData,
    ): List<Component> {
        BrandPageBymlImmersiveCarouselHiddenMetric.increment(
            Labels.STAGE withValue Stage.TILE_BUILDING,
            Labels.ASSIGNS_EXPERIMENT withValue data.assignsExperiment,
        )
        if (!data.assignsExperiment) return listOf()
        return listOf(
            SDUISpacerComponentFactory.buildComponent(
                componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(),
                spacingSpec = SDUISpacerComponentFactory.SpacingSpec.InvisibleSpacing,
                loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
                    componentName = componentName,
                    componentInstanceIdentifier = null,
                    requiredForPageLoadAnalytics = false,
                    requestId = context.requestId,
                ),
                onView = listOf(
                    Action(
                        assignSetting = AssignSettingAction(
                            settingName = LayoutBrandPageSettings.IMMERSIVE_BRAND_TILE_BYML_XP_261124.name,
                        ),
                    ),
                ),
            ),
        )
    }
}

data class BrandPageBrandsYouMayLikeUpdatedData(
    override val recommenderClassName: String? = null,
    override val onClickEventName: String?,
    override val recoveryKeys: List<BrandForEnrichment>,
    override val type: ComponentType?,
    val assignsExperiment: Boolean = false,
    val referralTile: BrandPageReferralTileState? = null,
    val products: BrandPageBrandsYouMayLikeProducts = BrandPageBrandsYouMayLikeProducts.NONE,
) : RecommenderDataWithBrandTiles {
    override val identifier: String? = null
}
