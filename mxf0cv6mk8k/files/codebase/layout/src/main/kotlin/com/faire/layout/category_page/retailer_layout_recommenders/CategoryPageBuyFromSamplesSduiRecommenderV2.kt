package com.faire.layout.category_page.retailer_layout_recommenders

import com.faire.category.CategoryTreeService
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.OnClickEventNames.CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL
import com.faire.layout.ProductForEnrichment
import com.faire.layout.category_page.constants.ApparelCategoryPageLayoutPriorities.SAMPLE_BRANDS
import com.faire.layout.product_tiles.policy.applyDiscoverOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder
import com.faire.layout.samples.BuyFromSamplesUpdatableElementRecommenderHelper
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.IdentifierBasedComponentRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LegacyLayoutElementBuilder
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.RecommenderDataWithSecondaryIdentifier
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005
import com.faire.proto.data.CategoryTreeNodeMetadata
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement.Placement.BELOW_BREADCRUMB
import com.faire.proto.data.LayoutElement.Platform.APP
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Emits the category-page buy-from-samples carousel as an SDUI [Component] directly. One carousel
 * is generated per food/beverage C1 in [generate] — persisted by the layout-calculator pipeline
 * under this class's own Dynamo column, scoped to the category via
 * [CategoryPageBuyFromSamplesSduiDataV2.secondaryIdentifier] — and rendered in [convert].
 *
 * Offline fetch is [CategoryPageBuyFromSamplesProductResolver]; online filter / dynamic copy is
 * [BuyFromSamplesUpdatableElementRecommenderHelper.resolveUpdate]; carousel chrome is
 * [RecommenderProductCarouselBuilder].
 *
 * The [CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL] `onClickEventName` is preserved so that
 * [CategoryPageFoodDrinkSampleBrandsRecommender]'s `finalAdjustment` still suppresses the sample
 * brands carousel whenever this carousel is present.
 *
 * Also serves the LayoutElement-only category-page endpoint
 * (`LayoutBrowseAndCategoryPageAction.categoryPage()`): [convert] wraps an equivalent
 * [com.faire.proto.data.LayoutElement] when
 * [LayoutCompilerContext.convertToLegacyLayoutElementComponents] is set, since that endpoint
 * extracts `Component.layoutElement`.
 */
@Singleton
@TagProductArea(ProductArea.SAMPLES_RETAILER)
internal class CategoryPageBuyFromSamplesSduiRecommenderV2 @Inject internal constructor(
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val categoryTreeService: CategoryTreeService,
    private val productResolver: CategoryPageBuyFromSamplesProductResolver,
    private val buyFromSamplesUpdatableElementRecommenderHelper: BuyFromSamplesUpdatableElementRecommenderHelper,
    private val productCarouselBuilder: RecommenderProductCarouselBuilder,
    private val genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
) : IdentifierBasedComponentRecommender<
    CategoryPageBuyFromSamplesSduiDataV2,
    CategoryPageBuyFromSamplesSduiUpdatedDataV2,
    > {

    override val config = RecommenderConfig(
        productTilePolicy = productTilePolicy { applyDiscoverOverlay() },
    )

    override fun generate(
        context: LayoutCalculatorContext,
        identifier: String,
    ): List<CategoryPageBuyFromSamplesSduiDataV2>? {
        val retailerToken = context.retailerToken ?: return null
        val retailer = layoutEntitiesProvider.getLayoutRetailer(retailerToken) ?: return null

        return categoryTreeService.getTree(retailerToken)
            .generalCategories
            .asSequence()
            .filter { it.treeNodeMetadata?.categoryGroup == CategoryTreeNodeMetadata.CategoryGroup.FOOD_AND_BEVERAGE }
            .mapNotNull { category ->
                val pathIdentifier = category.pathIdentifier ?: return@mapNotNull null
                val products = productResolver.resolveProductTokens(
                    retailer = retailer,
                    category = category,
                    sourceName = "CategoryPageBuyFromSamplesRecommender",
                ) ?: return@mapNotNull null
                CategoryPageBuyFromSamplesSduiDataV2(
                    onClickEventName = CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL,
                    secondaryIdentifier = pathIdentifier,
                    recoveryKeys = products.map { ProductForEnrichment(token = it) },
                )
            }
            .toList()
    }

    override fun update(
        context: LayoutCompilerContext,
        data: CategoryPageBuyFromSamplesSduiDataV2,
    ): CategoryPageBuyFromSamplesSduiUpdatedDataV2? {
        if (RetailerSessionData.fromSessionData(context.sessionData) == null) return null

        val retailerToken = context.retailerTokenOptional ?: return null
        val productTokens = data.recoveryKeys.map { it.token }
        val resolved = buyFromSamplesUpdatableElementRecommenderHelper.resolveUpdate(
            retailerToken = retailerToken,
            productTokens = productTokens,
            isMultiUserRetailer = context.isMultiUserRetailer,
        ) ?: return null

        return CategoryPageBuyFromSamplesSduiUpdatedDataV2(
            onClickEventName = data.onClickEventName,
            secondaryIdentifier = data.secondaryIdentifier,
            recoveryKeys = resolved.productTokens.map { ProductForEnrichment(token = it) },
            mainText = resolved.mainText,
            descriptionText = resolved.descriptionText,
        )
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: CategoryPageBuyFromSamplesSduiUpdatedDataV2,
        batch: TileBatch,
    ): List<Component> {
        val componentName = data.onClickEventName!!
        // The plain LayoutElement endpoint (LayoutBrowseAndCategoryPageAction.categoryPage()) extracts
        // Component.layoutElement and drops any Component without one. Once this recommender takes
        // over from the legacy recommender, serve that endpoint too by wrapping the equivalent
        // LayoutElement instead of building the native SDUI component.
        if (context.convertToLegacyLayoutElementComponents) {
            return listOf(
                genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
                    layoutElement = LegacyLayoutElementBuilder.buildProductCarouselElement(
                        context = context,
                        data = data,
                        batch = batch,
                        mainText = data.mainText,
                        placement = BELOW_BREADCRUMB,
                        loggingData = ComponentLoggingData(
                            componentContainerDefinition = ComponentContainerDefinitionConverter
                                .getComponentContainerDefinition(componentName),
                        ),
                        descriptionText = data.descriptionText,
                        categoryPageIdentifier = data.secondaryIdentifier,
                        platform = context.platform,
                        priority = SAMPLE_BRANDS,
                        retailerIdentifier = context.retailerTokenOptional?.id,
                    ),
                    requestId = context.requestId,
                ).toLegacyComponent(),
            )
        }
        // Match the legacy SDUICarouselComponentConverter category-page chrome: edge-to-edge on mobile
        // app (the builder's default), and XL tablet / XXL desktop horizontal margins on web.
        val componentContainerStyle = if (context.platform == APP) null else CATEGORY_PAGE_WEB_CONTAINER_STYLE
        val renderableTileAdaptor = renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
            sessionData = context.sessionData,
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005,
        )
        return productCarouselBuilder.buildProductCarousel(
            context = context,
            data = data,
            batch = batch,
            title = data.mainText,
            subtitle = data.descriptionText,
            componentName = componentName,
            componentContainerData = ComponentContainerDefinitionConverter
                .getProductComponentContainerData(componentName),
            componentContainerStyle = componentContainerStyle,
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = renderableTileAdaptor,
            ),
        )
    }
}

/**
 * Web horizontal margins for the category-page buy-from-samples carousel: `XL` on tablet, `XXL` on
 * desktop, matching the legacy
 * [com.faire.layout.server_driven_ui_converters.components.SDUICarouselComponentConverter] output for
 * [com.faire.proto.data.LayoutElement.DisplayPage.CATEGORY_PAGE].
 */
private val CATEGORY_PAGE_WEB_CONTAINER_STYLE: SDUIComponentContainerFactory.ComponentContainerStyleSpec =
    SDUIComponentContainerFactory.ComponentContainerStyleSpec(
        horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
            ResponsiveSpacing(
                tabletAndAbove = Spacing.XL,
                desktopAndAbove = Spacing.XXL,
            ),
        ),
    )

/**
 * Offline-generated data persisted to Dynamo for the category-page buy-from-samples carousel. Holds
 * only the ranked product recovery keys and the category scope ([secondaryIdentifier]); it must not
 * carry locale-dependent copy, which is resolved per request in
 * [CategoryPageBuyFromSamplesSduiRecommenderV2.update] and lives on [CategoryPageBuyFromSamplesSduiUpdatedDataV2].
 */
data class CategoryPageBuyFromSamplesSduiDataV2(
    override val recommenderClassName: String? = null,
    override val onClickEventName: String?,
    override val secondaryIdentifier: String?,
    override val recoveryKeys: List<ProductForEnrichment>,
) : RecommenderDataWithProductTiles, RecommenderDataWithSecondaryIdentifier {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.PRODUCT_TILE_CAROUSEL
    override val showVerticalImagery: Boolean? = null
}

/**
 * Request-scoped result of [CategoryPageBuyFromSamplesSduiRecommenderV2.update]: the filtered product
 * recovery keys plus the per-request translated [mainText] / [descriptionText] copy (including the
 * Faire Direct incentive variant). Never persisted to Dynamo — the translated strings only exist on
 * this "updated" type, not on the stored [CategoryPageBuyFromSamplesSduiDataV2].
 */
data class CategoryPageBuyFromSamplesSduiUpdatedDataV2(
    override val recommenderClassName: String? = null,
    override val onClickEventName: String?,
    override val secondaryIdentifier: String?,
    override val recoveryKeys: List<ProductForEnrichment>,
    val mainText: String,
    val descriptionText: String?,
) : RecommenderDataWithProductTiles, RecommenderDataWithSecondaryIdentifier {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.PRODUCT_TILE_CAROUSEL
    override val showVerticalImagery: Boolean? = null
}
