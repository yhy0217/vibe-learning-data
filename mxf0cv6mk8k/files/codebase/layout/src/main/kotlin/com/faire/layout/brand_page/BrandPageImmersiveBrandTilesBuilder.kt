package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionsRecorder
import com.faire.homepage.BrandHighlightGridComponentBuilder
import com.faire.layout.brand_page.metrics.BrandPageBymlImmersiveBrandDroppedMetric
import com.faire.layout.brand_page.metrics.BrandPageBymlImmersiveBrandDroppedMetric.Labels
import com.faire.layout.brand_page.metrics.BrandPageBymlImmersiveBrandDroppedMetric.Reason
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.BrandHighlightProductTileImageResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUIBrandHighlightTileFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIImmersiveBrandTileFactory
import com.faire.layout_compiler.BatchContext
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.localization.MoneyFormatter
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.BrandTile
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.Tile
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.settings.FulfilledByFaireSetting.ENABLE_SHARED_MINIMUM_COPY_CHANGES_261112
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.HttpUrl

/**
 * Builds the immersive brand tiles of the brand-page "brands you may like" carousel. A brand without a main image,
 * or with fewer than [PRODUCTS_PER_TILE] products that resolve into an image, is dropped; the first
 * [PRODUCTS_PER_TILE] products that resolve are kept.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageImmersiveBrandTilesBuilder @Inject constructor(
    private val impressionsRecorder: ImpressionsRecorder,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val navigationResolver: SDUINavigationLinkResolver,
    private val brandHighlightGridComponentBuilder: BrandHighlightGridComponentBuilder,
    private val moneyFormatter: MoneyFormatter,
) {
    fun buildTiles(
        context: LayoutCompilerContext,
        data: BrandPageBrandsYouMayLikeUpdatedData,
        batch: BatchContext,
    ): List<Tile> {
        val requestId = context.requestId ?: return listOf()
        val effectiveKeys = data.effectiveBrandTokens(context)
        val brandTilesByToken = batch.recoverBrandTiles(effectiveKeys)
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)

        val tiles = mutableListOf<Tile>()
        for (brandToken in effectiveKeys) {
            val brandTile = brandTilesByToken[brandToken]?.brandTile ?: continue
            val hydratedProducts = data.products.productsByBrand[brandToken].orEmpty()
                .mapNotNull { data.products.hydratedProducts[it.productToken] }
            tiles += buildTile(
                requestId = requestId,
                urlFactory = urlFactory,
                brandToken = brandToken,
                brandTile = brandTile,
                hydratedProducts = hydratedProducts,
                tilePosition = tiles.size,
            ) ?: continue
        }
        return tiles
    }

    private fun buildTile(
        requestId: String,
        urlFactory: UrlFactory,
        brandToken: Token<BRAND>,
        brandTile: BrandTile,
        hydratedProducts: List<LeanProductTile>,
        tilePosition: Int,
    ): Tile? {
        val mainImage = brandTile.image
        if (mainImage == null) {
            BrandPageBymlImmersiveBrandDroppedMetric.increment(
                Labels.REASON withValue Reason.MISSING_MAIN_IMAGE,
            )
            return null
        }
        val productImages = buildProductImages(hydratedProducts)
        if (productImages.size < PRODUCTS_PER_TILE) {
            BrandPageBymlImmersiveBrandDroppedMetric.increment(
                Labels.REASON withValue Reason.INSUFFICIENT_PRODUCT_IMAGES,
            )
            return null
        }

        val brandImpressionId = brandTile.impressionId ?: impressionsRecorder.generateImpressionId()
        val clickableProductImages = SDUIBrandHighlightTileFactory.withProductImageOnClicks(
            productImages = productImages.map { it.productImage },
            requestId = requestId,
            urlFactory = urlFactory,
            navigationResolver = navigationResolver,
        )
        return SDUIImmersiveBrandTileFactory.buildTile(
            brandTile = brandTile,
            brandToken = brandToken.id,
            mainImage = mainImage,
            brandImpressionId = brandImpressionId,
            insiderLabelTexts = brandHighlightGridComponentBuilder.insiderBadgeTexts(
                insiderBenefits = brandTile.insiderBenefits,
                insiderLabel = brandTile.insiderLabel,
                displayedThreshold = brandTile.insiderDisplayedThreshold,
            ),
            productImages = productImages.zip(clickableProductImages) { input, clickable ->
                input.copy(productImage = clickable)
            },
            productContainerDefinition = PRODUCT_CONTAINER_DEFINITION,
            tilePosition = tilePosition,
            onView = brandTile.settingsToAssignOnView
                .filter { it == ENABLE_SHARED_MINIMUM_COPY_CHANGES_261112.name }
                .map { Action(assignSetting = AssignSettingAction(settingName = it)) },
            onClick = listOf(
                buildBrandPageClickAction(
                    urlFactory = urlFactory,
                    brandToken = brandToken,
                    requestId = requestId,
                    brandImpressionId = brandImpressionId,
                ),
            ),
        )
    }

    private fun buildProductImages(
        hydratedProducts: List<LeanProductTile>,
    ): List<SDUIImmersiveBrandTileFactory.ProductImageInput> {
        return hydratedProducts.asSequence()
            .mapNotNull { leanProductTile ->
                BrandHighlightProductTileImageResolver.fromLeanProductTile(
                    leanProductTile = leanProductTile,
                    impressionId = impressionsRecorder.generateImpressionId(),
                )?.let { productImage ->
                    val displayPrice = leanProductTile.toDisplayPrice()
                    SDUIImmersiveBrandTileFactory.ProductImageInput(
                        productImage = productImage,
                        formattedPrice = displayPrice?.formattedWholesalePrice,
                        formattedDiscountPrice = displayPrice?.formattedDiscountPrice,
                    )
                }
            }
            .take(PRODUCTS_PER_TILE)
            .toList()
    }

    private fun buildBrandPageClickAction(
        urlFactory: UrlFactory,
        brandToken: Token<BRAND>,
        requestId: String,
        brandImpressionId: String,
    ): Action {
        return Action(
            navigate = NavigateAction(
                link = navigationResolver.resolveLink(
                    urlFactory.brandPage(brandToken.id).withReferenceContext(
                        requestId = requestId,
                        impressionId = brandImpressionId,
                    ),
                ),
            ),
        )
    }

    private fun LeanProductTile.toDisplayPrice(): DisplayPrice? {
        val wholesalePrice = minOptionWholesalePrice ?: return null
        return DisplayPrice(
            formattedWholesalePrice = formatPrice(wholesalePrice),
            formattedDiscountPrice = minOptionWholesalePromoPrice?.discountedItemPrice?.let(::formatPrice),
        )
    }

    private fun formatPrice(money: FaireMoney): String {
        return moneyFormatter.format(
            money = money,
            showCurrencySymbol = true,
            showCents = MoneyFormatter.ShowCents.NONZERO,
        )
    }

    private fun HttpUrl.withReferenceContext(requestId: String, impressionId: String): HttpUrl {
        return newBuilder()
            .addQueryParameter("requestId", requestId)
            .addQueryParameter("impressionId", impressionId)
            .build()
    }

    companion object {
        const val PRODUCTS_PER_TILE = 3

        private val PRODUCT_CONTAINER_DEFINITION = ProductContainerDefinition(
            productSurfaceContainer = ProductSurfaceContainer.BRAND_PAGE_SIMILAR_BRANDS_PRODUCTS,
        )
    }
}

private data class DisplayPrice(
    val formattedWholesalePrice: String,
    val formattedDiscountPrice: String?,
)
