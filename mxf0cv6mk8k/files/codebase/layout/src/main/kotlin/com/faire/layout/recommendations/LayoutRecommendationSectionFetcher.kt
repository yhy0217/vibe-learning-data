package com.faire.layout.recommendations

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.events.ComponentContainerData
import com.faire.events.ImpressionsRecorder
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.SDUISectionFactory
import com.faire.layout.SDUIViewLayoutFactory
import com.faire.layout.generateLayoutID
import com.faire.layout.homepage.MultiUserTeamUtils
import com.faire.layout.search.RecentlyViewedProductTokenFetcher
import com.faire.layout.sessions.CurrentSessionInfo
import com.faire.layout.sessions.RetailerSessionInfo
import com.faire.layout.tiles.TileService
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.localization.StringTranslator
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.GetLayoutRecommendationSectionRequest
import com.faire.proto.data.GetLayoutRecommendationSectionResponse
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutRecommendationSurface
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Section
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.proto.data.ViewLayout
import com.faire.proto.data.ViewLoggingData
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.scope.LegacyRenderingConfig
import com.faire.search.SearchRecommendedProductsClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAX_RECENTLY_VIEWED_TOKENS = 20
private const val MAX_IDEAS_FOR_YOU_TOKENS = 20
private const val MIN_TOKENS_FOR_CAROUSEL = 3
private const val LAYOUT_RECOMMENDATIONS_UNKNOWN_VIEW_INSTANCE_IDENTIFIER = "layout_recommendations_unknown"

/**
 * Builds [GetLayoutRecommendationSectionResponse] for [LayoutRecommendationSurface] values.
 * Each surface composes one or more carousels (e.g. recently viewed, ideas for you) for the same host page.
 */
@Singleton
internal class LayoutRecommendationSectionFetcher @Inject constructor(
    private val recentlyViewedProductTokenFetcher: RecentlyViewedProductTokenFetcher,
    private val searchRecommendedProductsClient: SearchRecommendedProductsClient,
    private val tileService: TileService,
    private val multiUserTeamUtils: MultiUserTeamUtils,
    private val stringTranslator: StringTranslator,
    private val layoutRecommendationsHelper: LayoutRecommendationsHelper,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val impressionsRecorder: ImpressionsRecorder,
    private val currentSessionInfoProvider: ActionScopedOptional<CurrentSessionInfo>,
) {

    fun getRecommendationSection(
        request: GetLayoutRecommendationSectionRequest,
        retailerToken: Token<RETAILER>?,
    ): GetLayoutRecommendationSectionResponse {
        val surface = request.recommendationSurface ?: LayoutRecommendationSurface.LAYOUT_RECOMMENDATION_SURFACE_UNKNOWN
        val requestId = ImpressionsRecorder.generateRequestId()

        val recommendationSurfaceHost = LayoutRecommendationHostContexts.forSurface(surface)
            ?: return GetLayoutRecommendationSectionResponse(
                viewLayout = emptyViewLayout(requestId = requestId),
            )

        return GetLayoutRecommendationSectionResponse(
            viewLayout = buildRecommendationViewLayout(
                recommendationSurfaceHost = recommendationSurfaceHost,
                request = request,
                retailerToken = retailerToken,
                requestId = requestId,
            ),
        )
    }

    /**
     * Composes all recommendation sections for this request (recently viewed, ideas for you, …)
     * for the given [recommendationSurfaceHost]. Carousel implementations differ by surface where logging differs.
     */
    private fun buildRecommendationViewLayout(
        recommendationSurfaceHost: LayoutRecommendationHostContext,
        request: GetLayoutRecommendationSectionRequest,
        retailerToken: Token<RETAILER>?,
        requestId: String,
    ): ViewLayout {
        val resolvedRetailerToken = retailerToken
            ?: return emptyHostViewLayout(recommendationSurfaceHost = recommendationSurfaceHost, requestId = requestId)

        if (recommendationSurfaceHost.componentDisplayPage == ComponentDisplayPage.ORDERS_PAGE && !hasPlacedOrder()) {
            return emptyHostViewLayout(recommendationSurfaceHost = recommendationSurfaceHost, requestId = requestId)
        }

        val carouselResults = buildCarouselSections(
            recommendationSurfaceHost = recommendationSurfaceHost,
            retailerToken = resolvedRetailerToken,
            requestId = requestId,
        )

        if (carouselResults.isEmpty()) {
            return emptyHostViewLayout(recommendationSurfaceHost = recommendationSurfaceHost, requestId = requestId)
        }

        val recorded = impressionsRecorder.storeImpressionRequest(
            request = request,
            path = recommendationSurfaceHost.impressionPath,
            requestId = requestId,
            componentContainerData = carouselResults.map { data ->
                ComponentContainerData.forProduct(
                    productSurfaceContainer = data.productSurfaceContainer,
                    productContainerVariant = data.productContainerVariant,
                )
            },
        )

        for (data in carouselResults) {
            impressionsRecorder.recordProductTiles(
                recordedImpressionRequest = recorded,
                containerName = data.productSurfaceContainer?.name,
                tiles = data.leanTiles,
                brandsByToken = data.brands,
                productSurfaceContainer = data.productSurfaceContainer,
                productContainerVariant = data.productContainerVariant,
            )
        }

        return SDUIViewLayoutFactory.createViewLayout(
            sections = carouselResults.map { it.section },
            displayPageType = recommendationSurfaceHost.viewDisplayPageType,
            viewInstanceIdentifier = recommendationSurfaceHost.viewInstanceIdentifier,
            requestId = requestId,
        )
    }

    private fun buildCarouselSections(
        recommendationSurfaceHost: LayoutRecommendationHostContext,
        retailerToken: Token<RETAILER>,
        requestId: String,
    ): List<CarouselSectionData> {
        return listOfNotNull(
            if (recommendationSurfaceHost.componentDisplayPage != ComponentDisplayPage.ORDERS_PAGE) {
                buildRecentlyViewedCarouselSection(
                    recommendationSurfaceHost = recommendationSurfaceHost,
                    retailerToken = retailerToken,
                    requestId = requestId,
                    sectionPosition = 0,
                )
            } else {
                null
            },
            buildIdeasForYouCarouselSection(
                recommendationSurfaceHost = recommendationSurfaceHost,
                retailerToken = retailerToken,
                requestId = requestId,
                sectionPosition = 0,
            ),
        ).mapIndexed { index, componentData ->
            componentData.copy(
                section = componentData.section.copy(
                    loggingData = componentData.section.loggingData?.copy(sectionPosition = index + 1),
                ),
            )
        }
    }

    private fun hasPlacedOrder(): Boolean {
        val retailerSessionInfo = currentSessionInfoProvider.getIfInScope() as? RetailerSessionInfo
        return retailerSessionInfo?.firstOrderAt != null
    }

    private fun buildRecentlyViewedCarouselSection(
        recommendationSurfaceHost: LayoutRecommendationHostContext,
        retailerToken: Token<RETAILER>,
        requestId: String,
        sectionPosition: Int,
    ): CarouselSectionData? {
        val productTokens = recentlyViewedProductTokenFetcher.getProductTokens(
            retailerToken = retailerToken,
            maxTokens = MAX_RECENTLY_VIEWED_TOKENS,
        )

        if (productTokens.size < MIN_TOKENS_FOR_CAROUSEL) return null

        val tileResults = tileService.fetchLeanProductTilesWithoutImpressionRecording(
            productTokens = productTokens,
            displayPage = recommendationSurfaceHost.componentDisplayPage,
            renderingConfig = LegacyRenderingConfig.DISCOVER,
        )

        val title = if (multiUserTeamUtils.shouldShowTeamInformation(retailerToken)) {
            stringTranslator.get("layout.recently_viewed.multi_users_retailer_title")
        } else {
            stringTranslator.get("layout.recently_viewed.title")
        }

        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        val brandsByToken = tileResults.brands.mapKeys { it.key.toToken<BRAND>() }

        val discoveryCarousel = layoutRecommendationsHelper.buildDiscoveryCarousel(
            leanProductTiles = tileResults.productTiles,
            brandsByToken = brandsByToken,
            title = title,
            urlFactory = urlFactory,
        )

        val componentContainerDefinition = ComponentContainerDefinitionConverter.getComponentContainerDefinition(
            recommendationSurfaceHost.recentlyViewedOnClickComponentName,
        )
        val productContainerDefinition = componentContainerDefinition?.productContainerDefinition!!

        val component = Component(
            id = generateLayoutID(),
            loggingData = ComponentLoggingData(
                componentName = recommendationSurfaceHost.recentlyViewedOnClickComponentName,
                componentType = LayoutElement.Type.PRODUCT_TILE_CAROUSEL.name,
                requestId = requestId,
                componentContainerDefinition = componentContainerDefinition,
            ),
            carouselComponent = discoveryCarousel.carouselComponent,
            onView = listOfNotNull(
                discoveryCarousel.settingName?.let { Action(assignSetting = AssignSettingAction(settingName = it)) },
            ),
        )

        val columnListLayout = SDUISectionFactory.createColumnListLayout()
        return CarouselSectionData(
            section = SDUISectionFactory.createLayoutSection(
                components = listOf(component),
                layout = columnListLayout,
                sectionPosition = sectionPosition,
                isRequiredForInteractivity = false,
                style = SectionStyle(
                    responsiveHorizontalPadding = ResponsiveSpacing(mobileAndAbove = Spacing.R),
                    responsiveBottomPadding = ResponsiveSpacing(mobileAndAbove = Spacing.R),
                ),
            ),
            leanTiles = tileResults.productTiles,
            brands = tileResults.brands,
            productSurfaceContainer = productContainerDefinition.productSurfaceContainer,
            productContainerVariant = productContainerDefinition.productContainerVariant,
        )
    }

    private fun buildIdeasForYouCarouselSection(
        recommendationSurfaceHost: LayoutRecommendationHostContext,
        retailerToken: Token<RETAILER>,
        requestId: String,
        sectionPosition: Int,
    ): CarouselSectionData? {
        val componentContainerDefinition = ComponentContainerDefinitionConverter.getComponentContainerDefinition(
            recommendationSurfaceHost.ideasForYouOnClickComponentName,
        )
        val productContainerDefinition = componentContainerDefinition?.productContainerDefinition!!

        val productTokens = fetchIdeasForYouProductTokens(
            componentDisplayPage = recommendationSurfaceHost.componentDisplayPage,
            retailerToken = retailerToken,
            requestId = requestId,
            productContainerDefinition = productContainerDefinition,
        )

        if (productTokens.size < MIN_TOKENS_FOR_CAROUSEL) return null

        val tileResults = tileService.fetchLeanProductTilesWithoutImpressionRecording(
            productTokens = productTokens,
            displayPage = recommendationSurfaceHost.componentDisplayPage,
            renderingConfig = LegacyRenderingConfig.DISCOVER,
        )

        val title = stringTranslator.get("layout.ideas_for_you.title")

        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        val brandsByToken = tileResults.brands.mapKeys { it.key.toToken<BRAND>() }

        val discoveryCarousel = layoutRecommendationsHelper.buildDiscoveryCarousel(
            leanProductTiles = tileResults.productTiles,
            brandsByToken = brandsByToken,
            title = title,
            urlFactory = urlFactory,
        )

        val component = Component(
            id = generateLayoutID(),
            loggingData = ComponentLoggingData(
                componentName = recommendationSurfaceHost.ideasForYouOnClickComponentName,
                componentType = LayoutElement.Type.PRODUCT_TILE_CAROUSEL.name,
                requestId = requestId,
                componentContainerDefinition = componentContainerDefinition,
            ),
            carouselComponent = discoveryCarousel.carouselComponent,
            onView = listOfNotNull(
                discoveryCarousel.settingName?.let { Action(assignSetting = AssignSettingAction(settingName = it)) },
            ),
        )

        val columnListLayout = SDUISectionFactory.createColumnListLayout()
        return CarouselSectionData(
            section = SDUISectionFactory.createLayoutSection(
                components = listOf(component),
                layout = columnListLayout,
                sectionPosition = sectionPosition,
                isRequiredForInteractivity = false,
                style = SectionStyle(
                    responsiveHorizontalPadding = ResponsiveSpacing(mobileAndAbove = Spacing.R),
                    responsiveBottomPadding = ResponsiveSpacing(mobileAndAbove = Spacing.R),
                ),
            ),
            leanTiles = tileResults.productTiles,
            brands = tileResults.brands,
            productSurfaceContainer = productContainerDefinition.productSurfaceContainer,
            productContainerVariant = productContainerDefinition.productContainerVariant,
        )
    }

    private fun fetchIdeasForYouProductTokens(
        componentDisplayPage: ComponentDisplayPage,
        retailerToken: Token<RETAILER>,
        requestId: String,
        productContainerDefinition: ProductContainerDefinition,
    ): List<String> {
        val response = when {
            componentDisplayPage == ComponentDisplayPage.ORDERS_PAGE
            -> searchRecommendedProductsClient.getHomeFeedRecommendationsForOrdersPage(
                retailerToken = retailerToken.id,
                requestId = requestId,
                maxNumResults = MAX_IDEAS_FOR_YOU_TOKENS,
                productContainerDefinition = productContainerDefinition,
            )
            componentDisplayPage == ComponentDisplayPage.CART_PAGE
            -> searchRecommendedProductsClient.getHomeFeedRecommendationsForCarts(
                retailerToken = retailerToken.id,
                requestId = requestId,
                maxNumResults = MAX_IDEAS_FOR_YOU_TOKENS,
                productContainerDefinition = productContainerDefinition,
            )
            componentDisplayPage == ComponentDisplayPage.POST_ORDER_CONFIRMATION_PAGE
            -> searchRecommendedProductsClient.getHomeFeedRecommendationsForPostOrderConfirmation(
                retailerToken = retailerToken.id,
                requestId = requestId,
                maxNumResults = MAX_IDEAS_FOR_YOU_TOKENS,
                productContainerDefinition = productContainerDefinition,
            )
            else -> return listOf()
        }
        return response.rpcProducts.map { it.token!! }
    }

    private fun emptyHostViewLayout(
        recommendationSurfaceHost: LayoutRecommendationHostContext,
        requestId: String,
    ): ViewLayout {
        return ViewLayout(
            id = recommendationSurfaceHost.viewInstanceIdentifier,
            loggingData = ViewLoggingData(
                viewDisplayPage = recommendationSurfaceHost.viewDisplayPageType,
                requestId = requestId,
                viewInstanceIdentifier = recommendationSurfaceHost.viewInstanceIdentifier,
            ),
        )
    }

    private fun emptyViewLayout(requestId: String): ViewLayout {
        return ViewLayout(
            id = generateLayoutID(),
            loggingData = ViewLoggingData(
                viewDisplayPage = DisplayPageType.DISPLAY_PAGE_TYPE_UNKNOWN,
                requestId = requestId,
                viewInstanceIdentifier = LAYOUT_RECOMMENDATIONS_UNKNOWN_VIEW_INSTANCE_IDENTIFIER,
            ),
        )
    }

    private data class CarouselSectionData(
        val section: Section,
        val leanTiles: List<LeanProductTile>,
        val brands: Map<String, LeanProductTile.Brand>,
        val productSurfaceContainer: ProductSurfaceContainer?,
        val productContainerVariant: ProductContainerVariant?,
    )
}
