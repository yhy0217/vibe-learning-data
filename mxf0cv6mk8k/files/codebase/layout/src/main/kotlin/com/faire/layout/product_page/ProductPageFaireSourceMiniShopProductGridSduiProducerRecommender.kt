package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.OnClickEventNames.PDP_FAIRE_SOURCE_MINI_SHOP_PRODUCT_GRID
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.policy.applyDiscoverOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.FaireSourceProductsService
import com.faire.layout.recommendations.sdui.GridFillCalculator
import com.faire.layout.recommendations.sdui.RecommenderProductGridBuilder
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIGridComponentFactory
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.typedRequest
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.Component
import com.faire.proto.data.GridComponent
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SearchFaireSourceProductsRequest.FaireSourceSurface
import com.faire.proto.data.Spacing
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Emits the product-page Faire Source mini shop product grid as an SDUI [Component] directly,
 * fetching ranked products via [FaireSourceProductsService].
 *
 * [produces] keeps the overfetched ranked list so layout eligibility can still fill a full 5×2 / 6×2.
 * [convert] then builds a `PRODUCT_TILE_GRID` with [RecommenderProductGridBuilder.buildStandardProductGrid]
 * from complete rows of resolved tiles.
 */
@Singleton
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender @Inject constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val faireSourceProductsService: FaireSourceProductsService,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
    private val productGridBuilder: RecommenderProductGridBuilder,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
) : ComponentProducerRecommender<ProductPageFaireSourceMiniShopProductGridUpdatedData>() {

    override val config = RecommenderConfig(
        maxTileOverride = MAXIMUM_RECOMMENDATION_TILES,
        productTilePolicy = productTilePolicy { applyDiscoverOverlay() },
    )

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            if (retailerSessionData() == null) return@produced null
            val retailerToken = context.retailerTokenOptional ?: return@produced null
            val brandToken = context.brand?.token?.toToken<BRAND>() ?: return@produced null
            val productToken = context.identifier?.toToken<PRODUCT>() ?: return@produced null
            val request = context.typedRequest<ProductPageLayoutRequest>() ?: return@produced null
            if (request.isSDUI != true) return@produced null

            if (!isEligibleFbfBrandAndRetailer(context, retailerToken)) return@produced null

            val rankedProducts = faireSourceProductsService.getRankedProductsWithCandidateSet(
                retailerToken = retailerToken,
                brandToken = brandToken,
                maxProducts = MAXIMUM_RECOMMENDATION_TILES,
                productToken = productToken,
                requestId = context.requestId,
                surface = FaireSourceSurface.FAIRE_SOURCE_PDP_MINI_SHOP,
            )
            if (rankedProducts.rpcProducts.isEmpty()) return@produced null

            ProductPageFaireSourceMiniShopProductGridUpdatedData(
                recoveryKeys = rankedProducts.rpcProducts.map { rpcProduct ->
                    ProductForEnrichment.fromProto(
                        rpcProduct,
                        postSlottingCandidateSetId = rankedProducts.postSlottingCandidateSetId,
                    )
                },
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: ProductPageFaireSourceMiniShopProductGridUpdatedData,
        batch: TileBatch,
    ): List<Component> {
        val requestInformation = actionScopedRequestInformation.getIfInScope()
        val isApp = requestInformation?.isMobileApp == true
        val componentName = resolveComponentName(requestInformation)
        val componentContainerData = ComponentContainerDefinitionConverter.getProductComponentContainerData(
            componentName,
        )

        // Cap resolved tiles, not candidates: unresolved or ineligible leading keys would eat the
        // 10/12 budget and leave a ragged last row. Registered against the context so the grid
        // builder reads the capped list through getEffectiveRecoveryKeys.
        val effectiveKeys = context.getEffectiveRecoveryKeys(data)
        val resolvedTiles = batch.recoverProductTiles(effectiveKeys)
        val resolvedKeys = effectiveKeys.filter { resolvedTiles.containsKey(it) }
        val surfacedCount = surfaceProductCount(resolvedKeys.size)
        if (surfacedCount == 0) return listOf()

        val surfacedKeys = resolvedKeys.take(surfacedCount)
        val renderData = data.copy(recoveryKeys = surfacedKeys)
        context.setModifiedRecoveryKeys(renderData, surfacedKeys)

        return productGridBuilder.buildStandardProductGrid(
            context = context,
            data = renderData,
            batch = batch,
            title = null,
            componentName = componentName,
            componentContainerData = componentContainerData,
            componentContainerStyle = FAIRE_SOURCE_MINI_SHOP_GRID_CONTAINER_STYLE,
            columnLayoutOverride = webColumnLayoutOverride(
                isApp = isApp,
                surfacedProductCount = surfacedCount,
            ),
            truncationBehaviour = if (isApp) MOBILE_CLIP_TRUNCATION else WEB_CLIP_TRUNCATION,
            responsiveTruncationBehaviour = RESPONSIVE_CLIP_TRUNCATION,
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                    sessionData = context.sessionData,
                    setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
                ),
                showFindSimilarCta = false,
            ),
        )
    }

    private fun isEligibleFbfBrandAndRetailer(
        context: LayoutCompilerContext,
        retailerToken: Token<RETAILER>,
    ): Boolean {
        val fulfilledByFaireStatus = context.brand?.fulfilledByFaireStatus ?: return false
        return faireFulfillmentEligibilityChecker.isFbfBenefitsBrandStatusAndRetailer(
            fulfilledByFaireStatus = fulfilledByFaireStatus,
            retailerToken = retailerToken,
        )
    }

    private fun webColumnLayoutOverride(
        isApp: Boolean,
        surfacedProductCount: Int,
    ): SDUIGridComponentFactory.ColumnLayoutSpec? {
        if (isApp) return null
        // Web only: mirror shop-more-from's responsive shape (2 / 4 / 5 / 5-or-6 at xLarge).
        return SDUIGridComponentFactory.ColumnLayoutSpec.Responsive(
            responsiveNumColumns = ResponsiveInt(
                mobileAndAbove = 2,
                tabletAndAbove = 4,
                desktopAndAbove = DESKTOP_AND_ABOVE_COLUMNS,
                xLargeAndAbove = xLargeColumns(surfacedProductCount),
            ),
        )
    }

    private fun resolveComponentName(requestInformation: RequestInformation?): String {
        val platformId = requestInformation?.platformId ?: UNKNOWN_PLATFORM_ID
        return "$platformId$PDP_FAIRE_SOURCE_MINI_SHOP_PRODUCT_GRID"
    }

    private fun retailerSessionData(): RetailerSessionData? {
        return RetailerSessionData.fromSessionData(sessionDataProvider.get())
    }

    private fun isPdpRedesignBtfEnabled(): Boolean {
        val retailerSessionData = retailerSessionData() ?: return false
        return PdpInfoHierarchyRedesignGate.isBelowTheFoldEnabled(settings, retailerSessionData)
    }

    /**
     * How many products to show for the current XP arm, counted against resolved tiles.
     *
     * Treatment only uses 12 when a full 6×2 is available; otherwise fall back to complete 5-column
     * rows (10, or 5 when only one row fills) so an 11- or 7-product set does not leave a ragged
     * second row. Control is always capped at 10 (5×2). Applied after eligibility and tile hydration
     * so restricted leading products do not eat the cap.
     */
    private fun surfaceProductCount(availableProductCount: Int): Int = GridFillCalculator.completeRowCount(
        availableProductCount = availableProductCount,
        columns = xLargeColumns(availableProductCount),
        maxRows = GRID_ROWS,
    )

    /**
     * xLarge web columns: 6 only for a full BTF redesign 6×2 (12 surfaced tiles), otherwise 5 so a
     * 10-tile fallback does not render as a ragged 6+4.
     */
    private fun xLargeColumns(surfacedProductCount: Int): Int =
        if (isPdpRedesignBtfEnabled() && surfacedProductCount >= MAXIMUM_RECOMMENDATION_TILES) {
            XLARGE_AND_ABOVE_COLUMNS
        } else {
            DESKTOP_AND_ABOVE_COLUMNS
        }

    companion object {
        /**
         * PDP Faire Source mini shop web grid is either 5×2 (control) or 6×2 (BTF redesign treatment).
         * Product caps are full-grid fills of those shapes — not independent "recommendation max" knobs.
         *
         * Matches shop-more-from sizing under [PdpInfoHierarchyRedesignGate.isBelowTheFoldEnabled]
         * (`PDP_INFO_HIERARCHY_REDESIGN_BTF_260810`).
         */
        private const val GRID_ROWS = 2
        const val DESKTOP_AND_ABOVE_COLUMNS = 5
        const val XLARGE_AND_ABOVE_COLUMNS = 6
        const val LEGACY_MAXIMUM_RECOMMENDATION_TILES = DESKTOP_AND_ABOVE_COLUMNS * GRID_ROWS
        const val MAXIMUM_RECOMMENDATION_TILES = XLARGE_AND_ABOVE_COLUMNS * GRID_ROWS

        val WEB_CLIP_TRUNCATION = GridComponent.TruncationBehaviour(
            clip = GridComponent.ClippedTruncationBehaviour(maxRows = WEB_CLIP_MAX_ROWS),
        )
        val MOBILE_CLIP_TRUNCATION = GridComponent.TruncationBehaviour(
            clip = GridComponent.ClippedTruncationBehaviour(maxRows = MOBILE_CLIP_MAX_ROWS),
        )
        val RESPONSIVE_CLIP_TRUNCATION = GridComponent.ResponsiveTruncationBehaviour(
            desktopAndAbove = WEB_CLIP_TRUNCATION,
            tabletAndAbove = WEB_CLIP_TRUNCATION,
            mobileAndAbove = MOBILE_CLIP_TRUNCATION,
        )

        private const val WEB_CLIP_MAX_ROWS = 2
        private const val MOBILE_CLIP_MAX_ROWS = 5
        private const val UNKNOWN_PLATFORM_ID = "unknown"
    }
}

private val FAIRE_SOURCE_MINI_SHOP_GRID_CONTAINER_STYLE: SDUIComponentContainerFactory.ComponentContainerStyleSpec =
    SDUIComponentContainerFactory.ComponentContainerStyleSpec(
        horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
            ResponsiveSpacing(
                desktopAndAbove = Spacing.SPACING_NONE,
                mobileAndAbove = Spacing.R,
            ),
        ),
        verticalSpacing = SDUIComponentContainerFactory.VerticalSpacing.ResponsiveSpacing(
            responsiveBottomSpacing = ResponsiveSpacing(
                tabletAndAbove = Spacing.L,
                mobileAndAbove = Spacing.R,
            ),
        ),
    )

internal data class ProductPageFaireSourceMiniShopProductGridUpdatedData(
    override val recommenderClassName: String? = null,
    override val recoveryKeys: List<ProductForEnrichment>,
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val onClickEventName: String? = null
    override val type: ComponentType = ComponentType.PRODUCT_TILE_GRID
    override val showVerticalImagery: Boolean? = null
}
