package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.LayoutBrandPageSettings.IMMERSIVE_BRAND_TILE_BYML_XP_261124
import com.faire.layout.brand_page.BrandsYouMayLikeRecommendationService.RecommendedProduct
import com.faire.layout.tiles.TileService
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.LeanProductTile
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

data class BrandPageBrandsYouMayLikeProducts(
    val productsByBrand: Map<Token<BRAND>, List<RecommendedProduct>>,
    val hydratedProducts: Map<Token<PRODUCT>, LeanProductTile>,
) {
    companion object {
        val NONE = BrandPageBrandsYouMayLikeProducts(productsByBrand = mapOf(), hydratedProducts = mapOf())
    }
}

/**
 * Hydrates every product [BrandsYouMayLikeRecommendationService] returned with the recommended brands in a single
 * batch, so the immersive brand tile does not issue one hydration per brand. Runs as its own graph node after the
 * with-products recommendation node and is consumed by [BrandPageBrandsYouMayLikeSduiRecommender]. Only the
 * treatment arm renders immersive tiles, so control skips the hydration.
 */
@Singleton
@TagProductArea(ProductArea.DISCOVERY_RECOMMENDATIONS)
class BrandPageBrandsYouMayLikeProductsProducer @Inject internal constructor(
    private val tileService: TileService,
    private val settings: Settings,
) : Producer {

    @Produces
    fun produces(
        context: LayoutCompilerContext,
        carouselGate: BrandPageCarouselGate,
        recommendation: Result<BrandPageBrandsYouMayLikeWithProductsRecommendation>,
    ): BrandPageBrandsYouMayLikeProducts {
        if (
            context.convertToLegacyLayoutElementComponents ||
            !carouselGate.shouldProduceCarouselData(context, BrandPageBrandsYouMayLikeSduiRecommender::class)
        ) {
            return BrandPageBrandsYouMayLikeProducts.NONE
        }
        val productsByBrand = recommendation.getOrNull()?.recommendation?.productsByBrand.orEmpty()
        val productTokens = productsByBrand.values.asSequence().flatten().map { it.productToken.id }.distinct().toList()
        if (productTokens.isEmpty()) return BrandPageBrandsYouMayLikeProducts.NONE
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData)
            ?: return BrandPageBrandsYouMayLikeProducts.NONE
        if (!settings.get(retailerSessionData, IMMERSIVE_BRAND_TILE_BYML_XP_261124)) {
            return BrandPageBrandsYouMayLikeProducts.NONE
        }

        val tiles = tileService.fetchLeanProductTilesWithoutImpressionRecording(
            productTokens = productTokens,
            displayPage = ComponentDisplayPage.BRAND_PAGE,
            filterRestrictedProducts = true,
        ).productTiles

        return BrandPageBrandsYouMayLikeProducts(
            productsByBrand = productsByBrand,
            hydratedProducts = tiles.associateBy { it.product!!.token!!.toToken<PRODUCT>() },
        )
    }
}
