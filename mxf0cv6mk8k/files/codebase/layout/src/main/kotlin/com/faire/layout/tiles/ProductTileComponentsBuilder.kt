package com.faire.layout.tiles

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.general_components.toAssignSettingActions
import com.faire.layout.generateLayoutID
import com.faire.layout.products.FindSimilarEducationEnricher
import com.faire.layout.products.FindSimilarTilePostProcessor
import com.faire.layout.products.ProductTileImageCarouselFields
import com.faire.layout.products.ProductTileImageCarouselHintContext
import com.faire.layout.retailers.RetailerMilestoneDataLoader
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIProductTileFactory
import com.faire.proto.data.Action
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.Tile.ProductTileVariant
import com.faire.proto.data.TileWrapperComponent
import com.faire.proto.logging.ProductSurfaceContainer
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val NUMBER_OF_TILES_REQUIRED_FOR_INTERACTIVITY_MOBILE = 4

private const val MAX_NUM_TILES_ON_FIRST_RENDER = 12
private const val TEST_MAX_NUM_TILES_ON_FIRST_RENDER = 3

@Singleton
internal class ProductTileComponentsBuilder @Inject constructor(
    private val sduiNavigationLinkResolver: SDUINavigationLinkResolver,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val env: Env,
    private val sessionDataProvider: SessionDataProvider,
    private val retailerMilestoneDataLoader: RetailerMilestoneDataLoader,
    private val findSimilarTilePostProcessor: FindSimilarTilePostProcessor,
) {
    fun buildProductTileComponents(
        tileRendering: ProductTileRenderingSpec,
        leanProductTiles: List<LeanProductTile>,
        brandsByToken: Map<Token<BRAND>, LeanProductTile.Brand>,
        numTilesRequiredForInteractivity: Int,
        settingsToAssignOnFirstProductView: Set<String>,
        requestId: String,
        urlFactory: UrlFactory,
        container: ProductSurfaceContainer,
        startIndex: Int,
        isFirstPage: Boolean,
        isImageCarouselEnabled: Boolean,
        variant: ProductTileVariant,
        productBatchViewEventName: String,
        componentName: String = container.name,
        impressionPath: String? = null,
        primaryNavigationContext: SDUIProductTileFactory.PdpReferenceContext? = null,
    ): List<Component> {
        val isMobileApp = requestInformationProvider.getIfInScope()?.isMobileApp ?: false
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get())
        val imageCarouselHintSeenCount = retailerSessionData?.let { sessionData ->
            ProductTileImageCarouselHintContext.getHintSeenCount(
                retailerMilestoneDataLoader = retailerMilestoneDataLoader,
                retailerToken = sessionData.retailerToken,
                isMobileApp = isMobileApp,
            )
        } ?: 0L

        val visibleLeanProductTiles = leanProductTiles.filter { leanTile ->
            leanTile.product?.let { product ->
                product.token != null && brandsByToken.containsKey(product.brandToken?.toToken<BRAND>())
            } ?: false
        }
        val carouselAppliedLeanProductTiles = ProductTileImageCarouselFields.applyToLeanProductTiles(
            tiles = visibleLeanProductTiles,
            isEnabled = isImageCarouselEnabled,
            pageNumber = if (isFirstPage) 1L else 2L,
            hintSeenCount = imageCarouselHintSeenCount,
        )
        val tiles = SDUIProductTileFactory.buildTiles(
            leanProductTiles = carouselAppliedLeanProductTiles,
            isMobileApp = isMobileApp,
            variant = variant,
            brandSource = SDUIProductTileFactory.TileBrandSource.MultipleBrands(brandsByToken),
            urlFactory = urlFactory,
            navigationResolver = sduiNavigationLinkResolver,
            onClickProvider = null,
            skipTileOnMissingBrand = true,
            primaryNavigationContext = primaryNavigationContext,
            tileRendering = tileRendering,
        )

        // Token of the first rendered tile with more than one image — derived from the built tile
        // list after SDUIProductTileFactory filtering, so tiles dropped due to missing brand or
        // product data are already excluded. Computed unconditionally so the AssignSettingAction
        // fires in both on and off buckets (ineligible users must not be bucketed).
        val firstCarouselTileToken = tiles
            .firstOrNull { tile ->
                val product = tile.productTile?.product ?: tile.productWithBrandInfoTile?.product
                val imageCount = product?.images.orEmpty().size
                val mediaItemCount = tile.renderableProductTile?.media?.content?.items.orEmpty().size
                (imageCount > 1) || (mediaItemCount > 1)
            }?.loggingData?.instanceIdentifier

        val pageLevelSettings = settingsToAssignOnFirstProductView.toAssignSettingActions()
        val firstTileImageCount = tiles.firstOrNull()?.let { tile ->
            val product = tile.productTile?.product ?: tile.productWithBrandInfoTile?.product
            val legacyImageCount = product?.images.orEmpty().size
            val mediaItemCount = tile.renderableProductTile?.media?.content?.items.orEmpty().size
            maxOf(legacyImageCount, mediaItemCount)
        } ?: 0
        val carouselHintContext = FindSimilarEducationEnricher.CarouselHintContext.forFirstTileHint(
            isCarouselEnabled = isImageCarouselEnabled,
            isFirstPage = isFirstPage,
            hintSeenCount = imageCarouselHintSeenCount,
            firstTileImageCount = firstTileImageCount,
        )

        val tilesWithEducation = findSimilarTilePostProcessor.applyToSduiTiles(
            tiles = tiles,
            isFirstPage = isFirstPage,
            isMobileApp = isMobileApp,
            carouselHintContext = carouselHintContext,
        )

        return tilesWithEducation.mapIndexed { index, tile ->
            val realIndex = startIndex + index
            val productToken = tile.loggingData!!.instanceIdentifier!!
            val isFirstCarouselTile = productToken == firstCarouselTileToken

            // Assign the carousel setting (with viewport scoping) on the first eligible rendered
            // tile in both on/off buckets so ineligible users are not bucketed into the experiment.
            val carouselAssignActions = if (isFirstPage && isFirstCarouselTile) {
                ProductTileImageCarouselFields.carouselOnViewActions(
                    isMobileApp = isMobileApp,
                    includeMilestone = isImageCarouselEnabled && carouselHintContext.hintTileIndex == index,
                )
            } else {
                listOf()
            }

            Component(
                loggingData = ComponentLoggingData(
                    componentName = componentName,
                    componentType = "TILE_WRAPPER_COMPONENT",
                    requestId = requestId,
                    impressionPath = impressionPath,
                    componentContainerDefinition = ComponentContainerDefinitionConverter.getComponentContainerDefinition(
                        container.name,
                    ),
                ),
                // Logging action + page-level settings only on first component;
                // per-tile settings are already on the tile's onView
                onView = listOf(
                    Action(
                        logEvent = LoggingAction(
                            eventName = productBatchViewEventName,
                            parameters = listOf(requestId, productToken),
                        ),
                    ),
                ) + (if (realIndex == 0) pageLevelSettings else listOf()) + carouselAssignActions,
                isRequiredForInteractivity = realIndex < numTilesRequiredForInteractivity,
                id = generateLayoutID(),
                tileWrapperComponent = TileWrapperComponent(
                    tile = tile,
                ),
            )
        }
    }

    fun getNumTilesRequiredForInteractivity(requestInformation: RequestInformation): Int {
        return if (requestInformation.isMobileApp) {
            NUMBER_OF_TILES_REQUIRED_FOR_INTERACTIVITY_MOBILE
        } else if (env.isTest) {
            TEST_MAX_NUM_TILES_ON_FIRST_RENDER
        } else {
            MAX_NUM_TILES_ON_FIRST_RENDER
        }
    }
}
