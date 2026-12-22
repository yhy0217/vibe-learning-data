package com.faire.layout.homepage

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.events.ComponentContainerData
import com.faire.homepage.critical_restocks.CriticalRestocksRanker
import com.faire.homepage.critical_restocks.CriticalRestocksRankingDebugInfoBuilder
import com.faire.homepage.critical_restocks.CriticalRestocksSelection
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.Arm
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.Selected
import com.faire.layout.CoreLayoutSetting.RESPONSIVE_MOBILE_TILE_WIDTH_260306
import com.faire.layout.CriticalRestocksThresholds
import com.faire.layout.LayoutCriticalRestocksSettings.HOMEPAGE_CRITICAL_RESTOCKS_CONFIG
import com.faire.layout.OnClickEventNames
import com.faire.layout.ProductForEnrichment
import com.faire.layout.general_components.SettingToAssignOnView
import com.faire.layout.general_components.toAssignSettingActions
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.product_tiles.presentation.toProductTileData
import com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUISpacerComponentFactory
import com.faire.layout_compiler.BatchContext
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.Component
import com.faire.proto.data.RankingCandidateDebugInfo
import com.faire.proto.data.RetrievalAndRankingDebugInfoPerProduct
import com.faire.proto.data.Tile.ProductTileVariant.CONDENSED
import com.faire.proto.data.Version
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.settings.HomePageSetting.HOMEPAGE_CRITICAL_RESTOCKS_XP_RELAUNCH_261119
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksSduiRecommender @Inject constructor(
    private val productCarouselBuilder: RecommenderProductCarouselBuilder,
    private val stringTranslator: StringTranslator,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val settings: Settings,
    private val candidatesEventRecorder: CriticalRestocksCandidatesEventRecorder,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
) : ComponentProducerRecommender<CriticalRestocksSduiData>() {

    override val config = RecommenderConfig(
        minTileOverride = 0,
    )

    @Produces
    fun produces(
        context: LayoutCompilerContext,
        selection: Result<CriticalRestocksSelection?>,
    ): RecommenderData? {
        return produced(context) {
            val selected = selection.getOrNull() as? Selected ?: return@produced null
            CriticalRestocksSduiData(
                onClickEventName = CAROUSEL_COMPONENT_NAME,
                recoveryKeys = selected.products.map { ProductForEnrichment(token = it.productToken) },
                dueFinalByProductToken = selected.products.associate { it.productToken.id to it.dueFinal },
                brandTokenByProductToken = selected.products.associate { it.productToken.id to it.brandToken },
                dlv2ScoreByProductToken = selected.products
                    .mapNotNull { product -> product.dlv2Score?.let { product.productToken.id to it } }
                    .toMap(),
                dueScoresComputedAt = selected.dueScoresComputedAt,
                arm = selected.arm,
                rankingDebugInfoByProductToken = selected.products
                    .mapNotNull { product -> product.rankingDebugInfo?.let { product.productToken.id to it } }
                    .toMap(),
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: CriticalRestocksSduiData,
        batch: TileBatch,
    ): List<Component> {
        val effectiveKeys = context.getEffectiveRecoveryKeys(data)
        val resolvedTiles = batch.recoverProductTiles(effectiveKeys)
        val thresholds = CriticalRestocksThresholds.from(settings.get(HOMEPAGE_CRITICAL_RESTOCKS_CONFIG))
        val renderedKeys = CriticalRestocksRanker.limitBrandsInFirstWindow(
            ordered = effectiveKeys.filter { it in resolvedTiles },
            thresholds = thresholds,
        ) { data.brandTokenByProductToken.getValue(it.token.id) }
        val renderedBrandCount = renderedKeys.distinctBy { data.brandTokenByProductToken.getValue(it.token.id) }.size
        if (!thresholds.meetsRenderGate(renderedKeys.size) || !thresholds.meetsMinBrands(renderedBrandCount)) {
            return listOf()
        }
        context.setModifiedRecoveryKeys(data, renderedKeys)
        val candidateTokens = renderedKeys.map { it.token.id }
        candidatesEventRecorder.record(
            sessionData = context.sessionData,
            requestId = context.requestId!!,
            arm = data.arm,
            productTokens = candidateTokens,
            dueScores = candidateTokens.map { data.dueFinalByProductToken.getValue(it) },
            dueScoresComputedAt = data.dueScoresComputedAt,
            brandTokens = candidateTokens.map { data.brandTokenByProductToken.getValue(it).id },
            dlv2Scores = candidateTokens.map { data.dlv2ScoreByProductToken[it] },
        )

        val assignExperimentOnView = listOf(
            SettingToAssignOnView(HOMEPAGE_CRITICAL_RESTOCKS_XP_RELAUNCH_261119.name),
        ).toAssignSettingActions()
        if (data.arm != Arm.TREATMENT) {
            val spacer = SDUISpacerComponentFactory.buildComponent(
                componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(),
                spacingSpec = SDUISpacerComponentFactory.SpacingSpec.InvisibleSpacing,
                onView = assignExperimentOnView,
                loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
                    componentName = SPACER_COMPONENT_NAME,
                    componentInstanceIdentifier = null,
                    requiredForPageLoadAnalytics = false,
                    requestId = context.requestId,
                ),
            )
            return listOf(spacer)
        }

        val requestInformation = actionScopedRequestInformation.getIfInScope()
        val supportsShopAll = requestInformation?.isAndroidApp != true ||
            requestInformation.isAppVersionAtLeast(ANDROID_REORDER_DEEP_LINK_MIN_VERSION)
        val isMobileApp = requestInformation?.isMobileApp == true
        val cta = if (supportsShopAll) {
            HomepageProductCarouselStyle.Cta(label = stringTranslator.get(SHOP_ALL_KEY), link = REORDER_HUB_PATH)
        } else {
            null
        }
        val renderableTileAdaptor = renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
            sessionData = context.sessionData,
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929,
        )
        val carouselComponents = productCarouselBuilder.buildProductCarousel(
            context = context,
            data = data,
            batch = batch,
            title = stringTranslator.get(TITLE_KEY),
            componentName = CAROUSEL_COMPONENT_NAME,
            componentContainerData = ComponentContainerData.forProduct(
                productSurfaceContainer = ProductSurfaceContainer.HOME_CRITICAL_RESTOCKS_CAROUSEL,
                productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
            ),
            variant = CONDENSED,
            carouselStyle = HomepageProductCarouselStyle.CAROUSEL_STYLE,
            componentContainerStyle = HomepageProductCarouselStyle.containerStyle(isMobileApp),
            ctaButton = cta?.button(isMobileApp),
            slateActionFallbackLabel = cta?.label,
            onView = assignExperimentOnView + Action(
                assignSetting = AssignSettingAction(settingName = RESPONSIVE_MOBILE_TILE_WIDTH_260306.name),
            ),
            tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = renderableTileAdaptor),
        )
        return carouselComponents.map { it.copy(id = CAROUSEL_COMPONENT_ID) }
    }

    companion object {
        const val CAROUSEL_COMPONENT_ID = "critical_restocks_carousel"
        const val CAROUSEL_COMPONENT_NAME = OnClickEventNames.CRITICAL_RESTOCKS_CAROUSEL
        const val SPACER_COMPONENT_NAME = "CRITICAL_RESTOCKS_ASSIGNMENT_SPACER"
        private const val TITLE_KEY = "layout.critical_restocks.title"
        private const val SHOP_ALL_KEY = "layout.server_driven_ui.shop_all"
        private const val REORDER_HUB_PATH = "/reorder"
        private val ANDROID_REORDER_DEEP_LINK_MIN_VERSION = Version(major = 26, minor = 42, patch = 0)
    }
}

internal data class CriticalRestocksSduiData(
    override val recommenderClassName: String? = null,
    override val onClickEventName: String?,
    override val recoveryKeys: List<ProductForEnrichment>,
    val dueFinalByProductToken: Map<String, Double>,
    val brandTokenByProductToken: Map<String, Token<BRAND>>,
    val dlv2ScoreByProductToken: Map<String, Double> = mapOf(),
    val dueScoresComputedAt: DateTime,
    val arm: Arm,
    val rankingDebugInfoByProductToken: Map<String, RankingCandidateDebugInfo>,
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.PRODUCT_TILE_CAROUSEL
    override val showVerticalImagery: Boolean? = null

    override fun recoverOrderedProductTiles(
        context: LayoutCompilerContext,
        batch: BatchContext,
    ): List<EnrichedProductTile> {
        val products = context.getEffectiveRecoveryKeys(this)
        val tilesByProduct = batch.recoverProductTiles(products)
        val renderedProducts = products.filter { it in tilesByProduct }
        return renderedProducts.mapIndexed { position, product ->
            val tile = tilesByProduct.getValue(product)
            val rankingDebugInfo = rankingDebugInfoByProductToken[product.token.id] ?: return@mapIndexed tile
            tile.copy(
                productTile = tile.productTile.copy(
                    retrievalAndRankingDebugInfo = RetrievalAndRankingDebugInfoPerProduct(
                        rankingDebugInfo = CriticalRestocksRankingDebugInfoBuilder.withRenderedPosition(
                            debugInfo = rankingDebugInfo,
                            position = position,
                        ),
                    ).toProductTileData(),
                ),
            )
        }
    }
}
