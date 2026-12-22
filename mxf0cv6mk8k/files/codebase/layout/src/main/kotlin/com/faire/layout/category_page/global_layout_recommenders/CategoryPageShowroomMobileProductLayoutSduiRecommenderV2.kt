package com.faire.layout.category_page.global_layout_recommenders

import com.faire.category.CategoryTreeService
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.LayoutElementIdentifier
import com.faire.layout.OnClickEventNames.GLOBAL_SHOWROOM_MOBILE_PRODUCT_BANNER
import com.faire.layout.OnClickEventNames.SHOWROOM_MOBILE_PRODUCT_BANNER_ON_CLICK_EVENT_NAME
import com.faire.layout.ProductForEnrichment
import com.faire.layout.category_page.constants.ApparelCategoryPageLayoutPriorities.SHOWROOM_MPP_PRODUCT_BANNER
import com.faire.layout.product_tiles.policy.applyDiscoverOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIButtonConverter
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout_compiler.ComponentPlatform
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.GlobalComponentRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LegacyLayoutElementBuilder
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderDataWithCTALink
import com.faire.layout_compiler.RecommenderDataWithPlatform
import com.faire.layout_compiler.RecommenderDataWithPriority
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.RecommenderDataWithSecondaryIdentifier
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005
import com.faire.proto.data.Action
import com.faire.proto.data.ButtonElement
import com.faire.proto.data.CategoryTreeNodeMetadata
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.NavigateAction
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY
import com.faire.proto.logging.ProductSurfaceContainer.CATEGORY_PRODUCT_RESULTS_SHOWROOM_MOBILE_PRODUCT_BANNER
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val CAROUSEL_BUTTON_CONTENT_DESCRIPTION = "CAROUSEL_CTA_BUTTON"

private const val LEGACY_SOURCE_NAME = "CategoryPageShowroomMobileProductLayoutSduiRecommender"

/**
 * Emits the category-page showroom mobile product banner as an SDUI [Component] directly.
 *
 * [generate] scaffolds one banner per apparel category path (Identifier/Global SDUI, persisted to
 * Dynamo under this class's name), while the per-request product fetch lives in
 * [CategoryPageShowroomMobileProductBannerFetcher]. The banner is APP-only.
 *
 * Also serves the legacy LayoutElement-only category-page endpoint
 * (`LayoutBrowseAndCategoryPageAction.categoryPage()`): [convert] wraps an equivalent
 * [LayoutElement] instead of building the native SDUI component when
 * [LayoutCompilerContext.convertToLegacyLayoutElementComponents] is set, since that endpoint
 * extracts `Component.layoutElement` and would otherwise silently drop this carousel.
 */
@Singleton
@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal class CategoryPageShowroomMobileProductLayoutSduiRecommenderV2 @Inject internal constructor(
    private val categoryTreeService: CategoryTreeService,
    private val layoutElementTranslator: LayoutElementTranslator,
    private val bannerFetcher: CategoryPageShowroomMobileProductBannerFetcher,
    private val productCarouselBuilder: RecommenderProductCarouselBuilder,
    private val genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val sduiNavigationLinkResolver: SDUINavigationLinkResolver,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
    private val stringTranslator: StringTranslator,
) : GlobalComponentRecommender<
    CategoryPageShowroomMobileProductSduiDataV2,
    CategoryPageShowroomMobileProductSduiDataV2,
    > {
    override val config = RecommenderConfig(
        productTilePolicy = productTilePolicy { applyDiscoverOverlay() },
    )

    override fun generate(context: LayoutCalculatorContext): List<CategoryPageShowroomMobileProductSduiDataV2> {
        val unfilteredCategoryTree = categoryTreeService.getUnfilteredTree()
        val allApparelCategoryPathIdentifiers = unfilteredCategoryTree
            .findCategoriesMatchingGroup(CategoryTreeNodeMetadata.CategoryGroup.APPAREL)
            .mapNotNull { it.pathIdentifier }

        val mainText = layoutElementTranslator.get("showroom.app_shop_showroom_products_banner.main_text")
        val ctaText = layoutElementTranslator.get("showroom.app_shop_showroom_products_banner.cta_text")

        return allApparelCategoryPathIdentifiers.map { pathIdentifier ->
            CategoryPageShowroomMobileProductSduiDataV2(
                secondaryIdentifier = pathIdentifier,
                onClickEventName = GLOBAL_SHOWROOM_MOBILE_PRODUCT_BANNER,
                mainText = mainText,
                ctaText = ctaText,
                priority = SHOWROOM_MPP_PRODUCT_BANNER,
                ctaLink = null,
                recoveryKeys = listOf(),
            )
        }
    }

    override fun update(
        context: LayoutCompilerContext,
        data: CategoryPageShowroomMobileProductSduiDataV2,
    ): CategoryPageShowroomMobileProductSduiDataV2? {
        if (RetailerSessionData.fromSessionData(context.sessionData) == null) return null

        val categoryPageIdentifier = data.secondaryIdentifier ?: return null
        val banner = bannerFetcher.fetch(
            context = context,
            categoryPageIdentifier = categoryPageIdentifier,
            sourceName = LEGACY_SOURCE_NAME,
        ) ?: return null

        return data.copy(
            ctaLink = banner.ctaLink,
            onClickEventName = SHOWROOM_MOBILE_PRODUCT_BANNER_ON_CLICK_EVENT_NAME,
            recoveryKeys = banner.productTokens.map { ProductForEnrichment(token = it) },
        )
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: CategoryPageShowroomMobileProductSduiDataV2,
        batch: TileBatch,
    ): List<Component> {
        val componentName = data.onClickEventName ?: return listOf()
        // mainText/ctaText are persisted as deferred LayoutElementTranslator keys ("[%%...%%]");
        // resolve them to the request locale here, mirroring how the legacy LayoutElement path is
        // translated at serving time.
        val title = layoutElementTranslator.translateSingleString(data.mainText) ?: data.mainText
        val ctaText = layoutElementTranslator.translateSingleString(data.ctaText) ?: data.ctaText
        // The plain LayoutElement endpoint (LayoutBrowseAndCategoryPageAction.categoryPage()) extracts
        // Component.layoutElement and drops any Component without one. Serve that endpoint by wrapping
        // the equivalent LayoutElement instead of building the native SDUI component. The logging
        // container definition intentionally derives from the GLOBAL_ event name, matching the
        // generation-time element (stamped before update() swaps the onClickEventName).
        if (context.convertToLegacyLayoutElementComponents) {
            return listOf(
                genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
                    layoutElement = LegacyLayoutElementBuilder.buildProductCarouselElement(
                        context = context,
                        data = data,
                        batch = batch,
                        mainText = title,
                        placement = null,
                        loggingData = ComponentLoggingData(
                            componentContainerDefinition = ComponentContainerDefinition(
                                productContainerDefinition = ProductContainerDefinition(
                                    productSurfaceContainer = CATEGORY_PRODUCT_RESULTS_SHOWROOM_MOBILE_PRODUCT_BANNER,
                                    productContainerVariant = PRODUCT_CONTAINER_VARIANT_EMPTY,
                                ),
                            ),
                        ),
                        categoryPageIdentifier = data.secondaryIdentifier,
                        platform = LayoutElement.Platform.APP,
                        priority = SHOWROOM_MPP_PRODUCT_BANNER,
                        retailerIdentifier = LayoutElementIdentifier.ALL,
                        ctaText = ctaText,
                        ctaLink = data.ctaLink,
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
            ctaButton = buildCtaButton(ctaText = ctaText, ctaLink = data.ctaLink)
                ?.let { SDUIButtonConverter.convertButtonElementToSDUIButton(it) },
            slateActionFallbackLabel = stringTranslator.get("layout.server_driven_ui.shop_all"),
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = renderableTileAdaptor,
            ),
        )
    }

    private fun buildCtaButton(ctaText: String, ctaLink: String?): ButtonElement? {
        val requestInformation = actionScopedRequestInformation.getIfInScope()
        val isMobile = requestInformation?.isWebMobile == true || requestInformation?.isMobileApp == true
        if (!isMobile && ctaText.isBlank()) {
            return null
        }
        if (ctaLink.isNullOrBlank()) {
            return null
        }

        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        val resolvedLink = if (ctaLink.startsWith("/")) {
            sduiNavigationLinkResolver.resolveLink(urlFactory.ctaLinkedPage(ctaLink))
        } else {
            urlFactory.tryParseAbsoluteUrl(ctaLink)?.let { sduiNavigationLinkResolver.resolveLink(it) } ?: ctaLink
        }

        return ButtonElement(
            variant = ButtonElement.ButtonVariant.TERTIARY,
            contentDescription = CAROUSEL_BUTTON_CONTENT_DESCRIPTION,
            icon = if (isMobile) FaireIcon(type = FaireIcon.Type.ARROW) else null,
            text = if (isMobile) null else ctaText,
            onClick = listOf(Action(navigate = NavigateAction(link = resolvedLink))),
        )
    }
}

data class CategoryPageShowroomMobileProductSduiDataV2(
    override val recommenderClassName: String? = null,
    override val secondaryIdentifier: String?,
    override val onClickEventName: String?,
    val mainText: String,
    val ctaText: String,
    override val priority: Long?,
    override val ctaLink: String?,
    override val recoveryKeys: List<ProductForEnrichment>,
) : RecommenderDataWithProductTiles,
    RecommenderDataWithSecondaryIdentifier,
    RecommenderDataWithPriority,
    RecommenderDataWithPlatform,
    RecommenderDataWithCTALink {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.PRODUCT_TILE_CAROUSEL
    override val showVerticalImagery: Boolean? = null
    override val platform: ComponentPlatform? = ComponentPlatform.APP
}
