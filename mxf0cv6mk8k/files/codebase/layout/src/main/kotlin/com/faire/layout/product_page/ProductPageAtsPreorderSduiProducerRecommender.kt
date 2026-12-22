package com.faire.layout.product_page

import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.OnClickEventNames.PDP_EVERGREEN_PREORDERS_CAROUSEL
import com.faire.layout.ProductForEnrichment
import com.faire.layout.isMobileClient
import com.faire.layout.product_tiles.policy.applyEvaluateOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommenderCarouselCtaButtonResolver
import com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder.Companion.STANDARD_PRODUCT_CAROUSEL_STYLE
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentFactory
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LegacyLayoutElementBuilder
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Placement.INLINE
import com.faire.proto.data.LayoutElement.Type.HIGHLIGHTED_PRODUCTS_CAROUSEL
import com.faire.proto.data.Tile.ProductTileVariant
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val NUM_PREORDER_PRODUCTS_ATS_CAROUSEL = 25
private const val MIN_PREORDER_FEATURED_SEASON_PRODUCTS = 10

private const val CAROUSEL_DESCRIPTION_STRING_KEY = "layout.api.product.preorder_carousel.description"
private const val CAROUSEL_CTA_STRING_KEY = "layout.api.product.preorder.cta"
private const val CAROUSEL_BUTTON_CTA_STRING_KEY = "layout.api.product.preorder_carousel.button_text"
private const val SHOP_ALL_STRING_KEY = "layout.server_driven_ui.shop_all"

private const val PREORDER_CAROUSEL_MIN_TILES = 1

/** The carousel is mobile-app only, where `SDUICarouselComponentConverter` leaves tile spacing unset. */
private val PREORDER_CAROUSEL_STYLE = STANDARD_PRODUCT_CAROUSEL_STYLE.copy(
    tileSpacing = SDUICarouselComponentFactory.TileSpacingSpec.Unset,
)

/**
 * Emits the product-page evergreen-preorder carousel as an SDUI [Component] directly: a mobile-app-only
 * carousel shown on in-stock (non-preorderable) products that promotes the brand's latest preorder season.
 * The season, lineup, and brand-page CTA link are resolved by [PreorderSeasonLineupResolver].
 *
 * Also serves the legacy LayoutElement product-page endpoint: [convert] wraps an equivalent
 * [LayoutElement] instead of building the native SDUI component when
 * [LayoutCompilerContext.convertToLegacyLayoutElementComponents] is set, since that endpoint extracts
 * `Component.layoutElement`.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageAtsPreorderSduiProducerRecommender @Inject constructor(
    private val preorderSeasonLineupResolver: PreorderSeasonLineupResolver,
    private val productCarouselBuilder: RecommenderProductCarouselBuilder,
    private val carouselCtaButtonResolver: RecommenderCarouselCtaButtonResolver,
    private val genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
    private val stringTranslator: StringTranslator,
) : ComponentProducerRecommender<ProductPageAtsPreorderSduiData>() {

    override val config = RecommenderConfig(
        minTileOverride = PREORDER_CAROUSEL_MIN_TILES,
        productTilePolicy = productTilePolicy { applyEvaluateOverlay() },
    )

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            if (context.sessionData.isLoggedOut) return@produced null
            if (RetailerSessionData.fromSessionData(context.sessionData) == null) return@produced null

            val product = context.product ?: return@produced null
            val brandName = context.brand?.name ?: return@produced null
            if (!context.requestInformation.isMobileApp) return@produced null
            if (product.preorderable != false) return@produced null

            val brandToken = product.brandToken?.toToken<BRAND>() ?: return@produced null
            val lineup = preorderSeasonLineupResolver.resolve(
                brandToken = brandToken,
                numProducts = NUM_PREORDER_PRODUCTS_ATS_CAROUSEL,
                minProducts = MIN_PREORDER_FEATURED_SEASON_PRODUCTS,
            ) ?: return@produced null

            ProductPageAtsPreorderSduiData(
                platformId = context.requestInformation.platformId,
                mainText = lineup.seasonName,
                descriptionText = stringTranslator.get(CAROUSEL_DESCRIPTION_STRING_KEY, brandName),
                buttonCtaText = stringTranslator.get(CAROUSEL_BUTTON_CTA_STRING_KEY, lineup.seasonName),
                ctaLink = lineup.ctaLink,
                recoveryKeys = lineup.productTokens.map { ProductForEnrichment(token = it) },
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: ProductPageAtsPreorderSduiData,
        batch: TileBatch,
    ): List<Component> {
        val componentName = data.onClickEventName
        val ctaText = stringTranslator.get(CAROUSEL_CTA_STRING_KEY)

        if (context.convertToLegacyLayoutElementComponents) {
            return listOf(
                genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
                    layoutElement = LegacyLayoutElementBuilder.buildProductCarouselElement(
                        context = context,
                        data = data,
                        batch = batch,
                        mainText = data.mainText,
                        descriptionText = data.descriptionText,
                        placement = INLINE,
                        type = HIGHLIGHTED_PRODUCTS_CAROUSEL,
                        ctaText = ctaText,
                        ctaLink = data.ctaLink,
                    ).copy(
                        buttonCtaText = data.buttonCtaText,
                        isHighlightedBrandForPromotionalEvent = false,
                    ),
                    requestId = context.requestId,
                ).toLegacyComponent(),
            )
        }

        val renderableTileAdaptor = renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
            sessionData = context.sessionData,
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
        )

        return productCarouselBuilder.buildProductCarousel(
            context = context,
            data = data,
            batch = batch,
            title = data.mainText,
            componentName = componentName,
            componentContainerData = ComponentContainerDefinitionConverter
                .getProductComponentContainerData(componentName),
            variant = ProductTileVariant.EVALUATE_TILE,
            carouselStyle = PREORDER_CAROUSEL_STYLE,
            subtitle = data.descriptionText,
            legacyCtaButton = carouselCtaButtonResolver.resolve(
                isMobile = context.requestInformation.isMobileClient,
                ctaText = ctaText,
                ctaLink = data.ctaLink,
            ),
            slateActionFallbackLabel = stringTranslator.get(SHOP_ALL_STRING_KEY),
            tileRendering = ProductTileRenderingSpec(
                includeBrandInfo = false,
                renderableTileAdaptor = renderableTileAdaptor,
            ),
        )
    }
}

internal data class ProductPageAtsPreorderSduiData(
    override val recommenderClassName: String? = null,
    val platformId: String,
    val mainText: String,
    val descriptionText: String,
    val buttonCtaText: String,
    val ctaLink: String,
    override val recoveryKeys: List<ProductForEnrichment>,
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.HIGHLIGHTED_PRODUCTS_CAROUSEL
    override val showVerticalImagery: Boolean? = null

    /** Platform-scoped evergreen-preorder carousel name, matching the legacy recommender's element. */
    override val onClickEventName: String
        get() = "$platformId$PDP_EVERGREEN_PREORDERS_CAROUSEL"
}
