package com.faire.layout.category_page.global_layout_recommenders

import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.LayoutElementIdentifier
import com.faire.layout.OnClickEventNames.APPAREL_NEW_PRODUCTS_CAROUSEL_ON_CLICK_EVENT_NAME
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.policy.applyDiscoverOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout_compiler.ComponentPlatform
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.GlobalComponentRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LegacyLayoutElementBuilder
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithPlatform
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.RecommenderDataWithSecondaryIdentifier
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Placement.BELOW_BREADCRUMB
import com.faire.proto.data.LayoutElement.Platform.WEB_MOBILE
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import jakarta.inject.Inject
import jakarta.inject.Singleton

// Category-page product carousels use XL tablet / XXL desktop horizontal margins, narrower than the
// XXL/XXL default the shared builder applies on other surfaces. This carousel is served on web only.
private val CATEGORY_PAGE_CONTAINER_STYLE = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
    horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
        ResponsiveSpacing(tabletAndAbove = Spacing.XL, desktopAndAbove = Spacing.XXL),
    ),
)

/**
 * Emits the category-page apparel new-products carousel as a native SDUI [Component]. This is an
 * offline ([GlobalComponentRecommender]) recommender: [generate] persists one
 * [CategoryPageNewApparelProductDataV2] per apparel category to Dynamo (keyed by category via
 * [RecommenderDataWithSecondaryIdentifier]), [update] narrows to the requested category, and
 * [convert] builds the carousel via [RecommenderProductCarouselBuilder]. Data fetching is shared via
 * [CategoryPageNewApparelProductCarouselResolver].
 *
 * Also serves the legacy LayoutElement-only category-page endpoint
 * (`LayoutBrowseAndCategoryPageAction.categoryPage()`): [convert] wraps an equivalent [LayoutElement]
 * instead of building the native SDUI component when
 * [LayoutCompilerContext.convertToLegacyLayoutElementComponents] is set, since that endpoint extracts
 * `Component.layoutElement` and would otherwise silently drop this carousel.
 */
@Singleton
@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal class CategoryPageNewApparelProductLayoutSduiRecommenderV2 @Inject internal constructor(
    private val carouselResolver: CategoryPageNewApparelProductCarouselResolver,
    private val nextOrActivePromotionalEventFetcher: NextOrActivePromotionalEventFetcher,
    private val stringTranslator: StringTranslator,
    private val productCarouselBuilder: RecommenderProductCarouselBuilder,
    private val genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
) : GlobalComponentRecommender<CategoryPageNewApparelProductDataV2, CategoryPageNewApparelProductDataV2> {

    override val config = RecommenderConfig(
        productTilePolicy = productTilePolicy { applyDiscoverOverlay() },
    )

    override fun generate(context: LayoutCalculatorContext): List<CategoryPageNewApparelProductDataV2> {
        return carouselResolver.resolveCarousels(
            productContainerDefinition = ComponentContainerDefinitionConverter
                .getComponentContainerDefinition(APPAREL_NEW_PRODUCTS_CAROUSEL_ON_CLICK_EVENT_NAME)
                ?.productContainerDefinition,
        ).map { carousel ->
            CategoryPageNewApparelProductDataV2(
                recommenderClassName = getRecommenderClassName(),
                categoryPageIdentifier = carousel.categoryPathIdentifier,
                recoveryKeys = carousel.productTokens.map { ProductForEnrichment(token = it) },
            )
        }
    }

    override fun update(
        context: LayoutCompilerContext,
        data: CategoryPageNewApparelProductDataV2,
    ): CategoryPageNewApparelProductDataV2? {
        if (RetailerSessionData.fromSessionData(context.sessionData) == null) return null

        if (nextOrActivePromotionalEventFetcher.isEventActive(context.retailerToken)) return null

        // Drop carousels whose category is not present for this request (per-category narrowing).
        // The localized title is resolved lazily in convert().
        context.categoryTree.findCategoryByPathIdentifier(data.categoryPageIdentifier!!) ?: return null

        return data
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: CategoryPageNewApparelProductDataV2,
        batch: TileBatch,
    ): List<Component> {
        val componentName = data.onClickEventName!!
        val category = context.categoryTree.findCategoryByPathIdentifier(data.categoryPageIdentifier!!)
            ?: return listOf()
        val title = stringTranslator.get(
            "layout.category_page_new_apparel_products.title",
            category.name!!,
        )
        // The plain LayoutElement endpoint (LayoutBrowseAndCategoryPageAction.categoryPage()) extracts
        // Component.layoutElement and drops any Component without one. Serve that endpoint by wrapping
        // the equivalent LayoutElement instead of building the native SDUI component.
        if (context.convertToLegacyLayoutElementComponents) {
            return listOf(
                genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
                    layoutElement = LegacyLayoutElementBuilder.buildProductCarouselElement(
                        context = context,
                        data = data,
                        batch = batch,
                        mainText = title,
                        placement = BELOW_BREADCRUMB,
                        loggingData = ComponentLoggingData(
                            componentContainerDefinition = ComponentContainerDefinitionConverter
                                .getComponentContainerDefinition(componentName),
                        ),
                        categoryPageIdentifier = data.categoryPageIdentifier,
                        platform = WEB_MOBILE,
                        retailerIdentifier = LayoutElementIdentifier.ALL,
                    ),
                    requestId = context.requestId,
                ).toLegacyComponent(),
            )
        }
        val renderableTileAdaptor = renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
            sessionData = context.sessionData,
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005,
        )
        return productCarouselBuilder.buildProductCarousel(
            context = context,
            data = data,
            batch = batch,
            title = title,
            componentName = componentName,
            componentContainerData = ComponentContainerDefinitionConverter
                .getProductComponentContainerData(componentName),
            componentContainerStyle = CATEGORY_PAGE_CONTAINER_STYLE,
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = renderableTileAdaptor,
            ),
        )
    }

    /**
     * Suppresses this carousel when a sibling recommender occupies a top placement on the page.
     */
    override fun finalAdjustment(
        context: LayoutCompilerContext,
        ownData: CategoryPageNewApparelProductDataV2,
        allRecommenderData: List<RecommenderData>,
    ): CategoryPageNewApparelProductDataV2? {
        return if (CategoryPageNewApparelProductConflictRules.isSuppressedByConflictingSibling(allRecommenderData)) null else ownData
    }
}

data class CategoryPageNewApparelProductDataV2(
    override val recommenderClassName: String?,
    val categoryPageIdentifier: String?,
    override val recoveryKeys: List<ProductForEnrichment>,
) : RecommenderDataWithProductTiles,
    RecommenderDataWithSecondaryIdentifier,
    RecommenderDataWithPlatform {
    override val identifier: String? = null
    override val onClickEventName: String? = APPAREL_NEW_PRODUCTS_CAROUSEL_ON_CLICK_EVENT_NAME
    override val type: ComponentType? = ComponentType.PRODUCT_TILE_CAROUSEL
    override val showVerticalImagery: Boolean? = null
    override val secondaryIdentifier: String? = categoryPageIdentifier
    override val platform: ComponentPlatform? = ComponentPlatform.WEB
    override val placement: LayoutElement.Placement? = LayoutElement.Placement.BELOW_BREADCRUMB
}
