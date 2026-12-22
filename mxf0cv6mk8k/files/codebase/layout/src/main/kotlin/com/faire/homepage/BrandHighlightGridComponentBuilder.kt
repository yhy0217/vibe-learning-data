package com.faire.homepage

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.enrichment.products.ProductTileProgramTagsBuilder
import com.faire.events.ImpressionsRecorder
import com.faire.layout.ProductTileServiceResults
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.BrandHighlightProductTileImageResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUIBrandHighlightTileFactory
import com.faire.layout.tiles.TileService
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.proto.data.Action
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.BrandHighlightTile
import com.faire.proto.data.BrandTile
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.InsiderLabel
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.Tile
import com.faire.proto.data.TileLoggingData
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder.Companion.InsiderBenefitsWithLabel
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandHighlightGridComponentBuilder @Inject constructor(
    private val impressionsRecorder: ImpressionsRecorder,
    private val sduiNavigationLinkResolver: SDUINavigationLinkResolver,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val tileService: TileService,
    private val stringTranslator: StringTranslator,
    private val moneyFormatter: MoneyFormatter,
) {
    fun resolveTileData(
        brandToken: Token<BRAND>,
        rpcProducts: List<RpcProduct>,
        displayPage: ComponentDisplayPage,
        numProductsPerTile: Int,
    ): BrandHighlightTileData? {
        val productTokens = rpcProducts.mapNotNull { it.token }
        if (productTokens.size < numProductsPerTile) return null

        val tileResults = fetchTiles(productTokens, displayPage)
        // The products service overfetches, so take the first products that resolve into an image and ignore
        // the surplus rather than letting an unresolved product cost the tile.
        val productImages = tileResults.productTiles.mapNotNull { leanProductTile ->
            BrandHighlightProductTileImageResolver.fromLeanProductTile(
                leanProductTile = leanProductTile,
                impressionId = impressionsRecorder.generateImpressionId(),
            )
        }.take(numProductsPerTile)

        if (productImages.size < numProductsPerTile) return null
        if (tileResults.brands[brandToken.id]?.profileImage == null) return null

        return BrandHighlightTileData(
            productImages = productImages,
            urlProductTokens = productImages.mapNotNull { it.productToken },
            impressionId = impressionsRecorder.generateImpressionId(),
        )
    }

    fun buildCompleteYourCartTile(
        brandToken: Token<BRAND>,
        brandTile: BrandTile,
        tileData: BrandHighlightTileData,
        requestId: String,
    ): Tile? {
        val resolvedBrandToken = brandTile.token ?: brandToken.id
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        val brandPageUrl = urlFactory.brandPageAllProductsWithReferenceContext(
            brandToken = resolvedBrandToken,
            requestId = requestId,
            impressionId = tileData.impressionId,
            productTokens = tileData.urlProductTokens,
        )
        val onClick = listOf(
            Action(
                navigate = NavigateAction(
                    link = sduiNavigationLinkResolver.resolveLink(brandPageUrl),
                ),
            ),
        )

        val brandHighlightTile = SDUIBrandHighlightTileFactory.createCompleteYourCart(
            brandInfo = SDUIBrandHighlightTileFactory.BrandInfoConfig(
                brandToken = resolvedBrandToken,
                impressionId = tileData.impressionId,
                brandName = brandTile.name.orEmpty(),
                avatarImage = brandTile.profileImage ?: return null,
                isFaireSource = brandTile.faireSourceLabel != null,
                minimumOrderAmount = brandTile.minimumOrderAmount,
                reviews = brandTile.avgBrandReviewRating,
                insiderLabelTexts = insiderBadgeTexts(
                    insiderBenefits = brandTile.insiderBenefits,
                    insiderLabel = brandTile.insiderLabel,
                    displayedThreshold = brandTile.insiderDisplayedThreshold,
                ),
                faireSourceLabel = brandTile.faireSourceLabel,
                insiderBenefits = brandTile.insiderBenefits,
            ),
            productImages = SDUIBrandHighlightTileFactory.withProductImageOnClicks(
                productImages = tileData.productImages,
                requestId = requestId,
                urlFactory = urlFactory,
                navigationResolver = sduiNavigationLinkResolver,
            ),
        )

        return Tile(
            brandHighlightTile = brandHighlightTile,
            loggingData = TileLoggingData(instanceIdentifier = brandToken.id),
            onClick = onClick,
        )
    }

    private fun fetchTiles(
        productTokens: List<String>,
        displayPage: ComponentDisplayPage,
    ): ProductTileServiceResults {
        return tileService.fetchLeanProductTilesWithoutImpressionRecording(
            productTokens = productTokens,
            displayPage = displayPage,
        )
    }

    fun insiderBadgeTexts(
        insiderBenefits: ApplicableMembershipBenefits?,
        insiderLabel: InsiderLabel?,
        displayedThreshold: FaireMoney?,
    ): List<String> {
        val shortLabels = insiderBenefits?.let { benefits ->
            ProductTileProgramTagsBuilder.build(
                faireSourceLabel = null,
                insiderBenefitsWithLabel = InsiderBenefitsWithLabel(
                    insiderBenefits = benefits,
                    insiderLabel = insiderLabel,
                    displayedThreshold = displayedThreshold,
                ),
                brandPromoText = null,
                stringTranslator = stringTranslator,
                moneyFormatter = moneyFormatter,
            ).mapNotNull { it.body }
        }.orEmpty()

        return shortLabels.ifEmpty { listOfNotNull(insiderLabel?.text) }
    }
}

internal data class BrandHighlightTileData(
    val productImages: List<BrandHighlightTile.ProductTileImage>,
    val urlProductTokens: List<String>,
    val impressionId: String,
)
