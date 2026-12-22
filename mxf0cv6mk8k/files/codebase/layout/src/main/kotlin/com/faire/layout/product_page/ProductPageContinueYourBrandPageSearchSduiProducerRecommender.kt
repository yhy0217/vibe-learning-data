package com.faire.layout.product_page

import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.enrichment.products.ShouldShowVerticalImageChecker
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.LayoutProductDetailPageSettings.PDP_CONTINUE_YOUR_SEARCH_ENABLED
import com.faire.layout.LayoutProductDetailPageSettings.PDP_CONTINUE_YOUR_SEARCH_TITLE_MAX_QUERY_LENGTH
import com.faire.layout.LayoutServiceSetting.PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL_261027
import com.faire.layout.OnClickEventNames.PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL
import com.faire.layout.OnClickEventNames.PDP_CONTINUE_YOUR_SEARCH_TYPEAHEAD_CAROUSEL
import com.faire.layout.ProductForEnrichment
import com.faire.layout.general_components.toAssignSettingActions
import com.faire.layout.product_tiles.policy.applyEvaluateOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommenderCarouselCtaButtonResolver
import com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder
import com.faire.layout.search.BrandPageSearchRequestFlags
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIButtonComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIProductTileFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUISpacerComponentFactory
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.typedRequest
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.Action
import com.faire.proto.data.BrandPageSearchContext
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.Component
import com.faire.proto.data.ElementLoggingData
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.SDUIButton
import com.faire.proto.data.SearchBrandProductsRpcRequest.Caller
import com.faire.proto.data.SearchMakerProductsRequest
import com.faire.proto.data.SearchRequestReferrer
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.data.Tile.ProductTileVariant
import com.faire.scope.LegacyRenderingConfig.EVALUATE
import com.faire.search.SearchBrandProductsClient
import com.faire.search.SearchCoreSettings.BRAND_PAGE_TYPEAHEAD_PRODUCT_SUGGESTIONS_XP_261124
import com.faire.search.client.utils.RequestPaginationData
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.HttpUrl

private const val CONTINUE_YOUR_BRAND_PAGE_SEARCH_FILTER_MIN_TILES = 1
private const val CONTINUE_YOUR_BRAND_PAGE_SEARCH_MIN_PRODUCTS = 5
private const val CONTINUE_YOUR_BRAND_PAGE_SEARCH_MAX_PRODUCTS = 30
private const val BRAND_PAGE_SEARCH_RESULTS_PAGE_SIZE = 60
private const val TITLE_KEY = "layout.product.continue_your_search.title"
private const val BACK_TO_SEARCH_KEY = "layout.product.continue_your_search.back_to_my_search"
private const val SHOP_ALL_RESULTS_KEY = "layout.product.continue_your_search.shop_all_results"
private const val CTA_CONTENT_DESCRIPTION = "CAROUSEL_CTA_BUTTON"
private const val TRUNCATED_QUERY_SUFFIX = "…"

@Singleton
@TagProductArea(ProductArea.BRAND_PAGE_SEARCH)
class ProductPageContinueYourBrandPageSearchSduiProducerRecommender @Inject internal constructor(
    private val settings: Settings,
    private val searchBrandProductsClient: SearchBrandProductsClient,
    private val shouldShowVerticalImageChecker: ShouldShowVerticalImageChecker,
    private val stringTranslator: StringTranslator,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val sduiNavigationLinkResolver: SDUINavigationLinkResolver,
    private val productCarouselBuilder: RecommenderProductCarouselBuilder,
    private val carouselCtaButtonResolver: RecommenderCarouselCtaButtonResolver,
    private val carouselTileParityResolver: ProductPageCarouselTileParityResolver,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
) : ComponentProducerRecommender<ProductPageContinueYourBrandPageSearchSduiData>() {

    override val config = RecommenderConfig(
        minTileOverride = CONTINUE_YOUR_BRAND_PAGE_SEARCH_FILTER_MIN_TILES,
        maxTileOverride = BRAND_PAGE_SEARCH_RESULTS_PAGE_SIZE,
        badgeRenderingConfigOverride = EVALUATE,
        productTilePolicy = productTilePolicy { applyEvaluateOverlay() },
    )

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            if (!settings.get(PDP_CONTINUE_YOUR_SEARCH_ENABLED)) return@produced null
            val request = context.typedRequest<ProductPageLayoutRequest>() ?: return@produced null
            if (request.isSDUI != true) return@produced null
            val brandPageSearchContext = request.brandPageSearchContext ?: return@produced null
            val brandPageSearchQuery = brandPageSearchContext.query ?: return@produced null

            val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return@produced null
            val productToken = context.identifier?.toToken<PRODUCT>() ?: return@produced null
            val brandToken = context.brand?.token?.toToken<BRAND>() ?: return@produced null

            val showCarousel = if (brandPageSearchContext.origin == BrandPageSearchContext.Origin.SUGGESTIONS) {
                settings.get(retailerSessionData, BRAND_PAGE_TYPEAHEAD_PRODUCT_SUGGESTIONS_XP_261124)
            } else {
                settings.get(retailerSessionData, PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL_261027)
            }

            val response = searchBrandProductsClient.searchBrandProducts(
                caller = Caller.PDP_CONTINUE_BRAND_PAGE_SEARCH,
                brandToken = brandToken,
                retailerToken = retailerSessionData.retailerToken,
                paginationData = RequestPaginationData(
                    pageNumber = 1L,
                    pageSize = BRAND_PAGE_SEARCH_RESULTS_PAGE_SIZE.toLong(),
                ),
                query = brandPageSearchQuery,
                requestId = context.requestId,
                filterKeys = brandPageSearchContext.filterKeys,
                includeSalesPaused = BrandPageSearchRequestFlags.INCLUDE_SALES_PAUSED,
                rankingBoost = SearchMakerProductsRequest.RankingBoost(),
                referrer = SearchRequestReferrer(
                    referrerType = SearchRequestReferrerType.PRODUCT_PAGE_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL,
                ),
            )
            val productTokens = response.productTokens.filterNot { it == productToken }
            if (productTokens.size < CONTINUE_YOUR_BRAND_PAGE_SEARCH_MIN_PRODUCTS) return@produced null

            val recoveryKeys = productTokens.map { token ->
                ProductForEnrichment(
                    token = token,
                    postSlottingCandidateSetId = response.postSlottingCandidateSetId,
                )
            }

            ProductPageContinueYourBrandPageSearchSduiData(
                recommenderClassName = getRecommenderClassName(),
                recoveryKeys = recoveryKeys,
                query = brandPageSearchQuery,
                filterKeys = brandPageSearchContext.filterKeys,
                origin = brandPageSearchContext.origin,
                showVerticalImagery = shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brandToken)
                    .takeIf { it },
                isHiddenForExperiment = !showCarousel,
            )
        }
    }

    override fun finalAdjustment(
        context: LayoutCompilerContext,
        ownData: ProductPageContinueYourBrandPageSearchSduiData,
        allRecommenderData: List<RecommenderData>,
    ): ProductPageContinueYourBrandPageSearchSduiData? {
        val displayedProducts = ownData.displayedProducts(context)
        if (displayedProducts.isEmpty()) return null

        return ownData.copy(recoveryKeys = displayedProducts)
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: ProductPageContinueYourBrandPageSearchSduiData,
        batch: TileBatch,
    ): List<Component> {
        val isTypeahead = data.origin == BrandPageSearchContext.Origin.SUGGESTIONS
        val experimentName = if (isTypeahead) {
            BRAND_PAGE_TYPEAHEAD_PRODUCT_SUGGESTIONS_XP_261124.name
        } else {
            PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL_261027.name
        }
        val assignOnView = setOf(experimentName).toAssignSettingActions()
        val ctaText = stringTranslator.get(if (isTypeahead) SHOP_ALL_RESULTS_KEY else BACK_TO_SEARCH_KEY)
        val isMobileApp = context.platform == LayoutElement.Platform.APP
        val backToSearchUrl = buildBackToSearchUrl(context, data)
        val carousel = productCarouselBuilder.buildProductCarousel(
            context = context,
            data = data,
            batch = batch,
            title = stringTranslator.get(TITLE_KEY, mapOf("query" to titleQuery(data.query))),
            componentName = data.onClickEventName,
            componentContainerData = ComponentContainerDefinitionConverter
                .getProductComponentContainerData(data.onClickEventName),
            variant = ProductTileVariant.EVALUATE_TILE,
            carouselStyle = ProductPageCarouselStyleResolver.carouselStyle(
                isMobileApp,
                carouselTileParityResolver.showXLargeTile(context),
            ),
            componentContainerStyle = ProductPageCarouselStyleResolver.componentContainerStyle(isMobileApp),
            ctaButton = if (isMobileApp) null else backToSearchUrl?.let { buildWebCtaButton(it, ctaText) },
            legacyCtaButton = if (isMobileApp) {
                carouselCtaButtonResolver.resolve(
                    isMobile = true,
                    ctaText = null,
                    ctaLink = backToSearchUrl?.toString(),
                )
            } else {
                null
            },
            slateActionFallbackLabel = ctaText,
            onView = assignOnView,
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                    sessionData = context.sessionData,
                    setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
                ),
                includeBrandInfo = false,
            ),
            primaryNavigationContext = context.requestId?.let { requestId ->
                SDUIProductTileFactory.PdpReferenceContext(
                    referenceRequestId = requestId,
                    brandPageSearchContext = BrandPageSearchContext(
                        query = data.query,
                        filterKeys = data.filterKeys,
                        origin = data.origin,
                    ),
                )
            },
        )
        if (carousel.isEmpty() || !data.isHiddenForExperiment) return carousel

        return listOf(buildHiddenForExperimentComponent(context, data.onClickEventName, assignOnView))
    }

    private fun buildBackToSearchUrl(
        context: LayoutCompilerContext,
        data: ProductPageContinueYourBrandPageSearchSduiData,
    ): HttpUrl? {
        val brandToken = context.brand?.token?.toToken<BRAND>() ?: return null
        val linkBuilder = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
            .brandPage(brandToken)
            .newBuilder()
            .addQueryParameter("q", data.query)
            .addQueryParameter("scrollToGrid", "true")
            .addQueryParameter("fc", "true")
        if (data.filterKeys.isNotEmpty()) {
            linkBuilder.addQueryParameter("filters", data.filterKeys.joinToString(","))
        }
        return linkBuilder.build()
    }

    private fun buildWebCtaButton(url: HttpUrl, ctaText: String): SDUIButton? {
        return SDUIButtonComponentFactory.buildButton(
            style = SDUIButtonComponentFactory.StyleSpec(
                variant = ButtonUIElement.ButtonVariant.TERTIARY,
            ),
            label = ctaText,
            onClick = listOf(Action(navigate = NavigateAction(link = sduiNavigationLinkResolver.resolveLink(url)))),
            contentDescription = CTA_CONTENT_DESCRIPTION,
            loggingData = ElementLoggingData(),
        ).button
    }

    /**
     * Control's stand-in for a carousel treatment would show: it renders nothing but assigns the experiment when the
     * retailer reaches the same slot, directly above the mini shop, so both arms are assigned at the same point.
     */
    private fun buildHiddenForExperimentComponent(
        context: LayoutCompilerContext,
        componentName: String,
        assignOnView: List<Action>,
    ): Component {
        return SDUISpacerComponentFactory.buildComponent(
            componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(),
            spacingSpec = SDUISpacerComponentFactory.SpacingSpec.InvisibleSpacing,
            loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = componentName,
                componentInstanceIdentifier = null,
                requiredForPageLoadAnalytics = false,
                requestId = context.requestId,
                componentContainerData = ComponentContainerDefinitionConverter
                    .getProductComponentContainerData(componentName),
            ),
            onView = assignOnView,
        )
    }

    /**
     * The title quotes the shopper's query, so a long query is cut to the configured length and ends with an
     * ellipsis (…). The cut never splits a surrogate pair.
     */
    private fun titleQuery(query: String): String {
        val maxLength = settings.get(PDP_CONTINUE_YOUR_SEARCH_TITLE_MAX_QUERY_LENGTH)
        if (maxLength <= 0 || query.length <= maxLength) return query

        val cutAt = if (query[maxLength - 1].isHighSurrogate()) maxLength - 1 else maxLength
        return query.take(cutAt).trimEnd() + TRUNCATED_QUERY_SUFFIX
    }
}

data class ProductPageContinueYourBrandPageSearchSduiData(
    override val recommenderClassName: String,
    override val recoveryKeys: List<ProductForEnrichment>,
    val query: String,
    val filterKeys: List<String>,
    override val showVerticalImagery: Boolean? = null,
    val isHiddenForExperiment: Boolean = false,
    val origin: BrandPageSearchContext.Origin? = null,
) : RecommenderDataWithProductTiles {
    override val type: ComponentType =
        if (isHiddenForExperiment) ComponentType.NO_OP_LAYOUT_ELEMENT else ComponentType.PRODUCT_TILE_CAROUSEL
    override val identifier: String? = null
    override val onClickEventName: String = if (origin == BrandPageSearchContext.Origin.SUGGESTIONS) {
        PDP_CONTINUE_YOUR_SEARCH_TYPEAHEAD_CAROUSEL
    } else {
        PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL
    }

    fun displayedProducts(context: LayoutCompilerContext): List<ProductForEnrichment> {
        val products = context.getEffectiveRecoveryKeys(this)
        if (products.size < CONTINUE_YOUR_BRAND_PAGE_SEARCH_MIN_PRODUCTS) return listOf()

        return products.take(CONTINUE_YOUR_BRAND_PAGE_SEARCH_MAX_PRODUCTS)
    }
}
