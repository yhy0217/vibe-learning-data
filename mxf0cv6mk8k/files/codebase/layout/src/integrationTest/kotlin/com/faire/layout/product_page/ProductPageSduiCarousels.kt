package com.faire.layout.product_page

import com.faire.common.mapNotNullToSet
import com.faire.events.ImpressionTester
import com.faire.events.ProductImpression
import com.faire.layout.getComponentByName
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.Component
import com.faire.proto.data.LeanProductTile.ImageOrientation
import com.faire.proto.data.Tile
import com.faire.proto.data.ViewLayout
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer.PRODUCT_MINI_BRAND_SHOP_CONTEXTUAL
import com.faire.proto.tiles.presentation.RenderableProductTileMediaSection.MediaAspectRatio
import org.assertj.core.api.Assertions.assertThat

internal object ProductPageSduiCarousels {
    const val IMPRESSION_PATH = "/product-page-carousels"
    const val WEB_RECENTLY_VIEWED_PRODUCTS = "web_recently_viewed_products"
    const val IOS_RECENTLY_VIEWED_PRODUCTS = "ios_recently_viewed_products"
    const val WEB_SIMILAR_PRODUCTS = "web_products_you_might_also_like"
    const val IOS_SIMILAR_PRODUCTS = "ios_products_you_might_also_like"
}

internal fun ViewLayout.carouselNamed(componentName: String): CarouselComponent? =
    getComponentByName(componentName)?.carouselComponent

internal fun CarouselComponent.productTokens(): List<String> = tiles.productTokens()

internal fun CarouselComponent.assertMiniShopImpressions(
    impressionTester: ImpressionTester,
    expectedVariant: ProductContainerVariant,
    expectedCandidateSetId: String,
) {
    val request = impressionTester.getImpressionRequests().single { it.path == ProductPageSduiCarousels.IMPRESSION_PATH }
    with(request) {
        assertThat(productSurfaceContainers!!.split(", ")).contains(PRODUCT_MINI_BRAND_SHOP_CONTEXTUAL.name)
        assertThat(productContainerVariants!!.split(", ")).contains(expectedVariant.name)
    }
    val impressions = impressionTester.getProductImpressions().filter { it.productContainerVariant == expectedVariant }
    assertThat(impressions.map { it.productSurfaceContainer }).containsOnly(PRODUCT_MINI_BRAND_SHOP_CONTEXTUAL)
    assertProductImpressions(
        impressions = impressions,
        expectedRequestId = request.requestId,
        expectedCandidateSetId = expectedCandidateSetId,
    )
}

internal fun CarouselComponent.assertProductImpressions(
    impressions: List<ProductImpression>,
    expectedRequestId: String,
    expectedCandidateSetId: String,
) {
    val served = tiles.filter { it.buttonTile == null }.map { tile ->
        val metadata = tile.renderableProductTile?.metadata
        if (metadata != null) {
            metadata.productToken!! to metadata.loggingMetadata!!.impressionId!!
        } else {
            val product = tile.productTile!!.product!!.product!!
            product.token!! to product.impressionId!!
        }
    }
    assertThat(served.map { it.second }).isNotEmpty().doesNotHaveDuplicates().allSatisfy {
        assertThat(it).isNotBlank()
    }
    assertThat(impressions.map { it.productToken to it.impressionId!! }).containsExactlyInAnyOrderElementsOf(served)
    assertThat(impressions).allSatisfy { impression ->
        with(impression) {
            assertThat(requestId).isEqualTo(expectedRequestId)
            assertThat(postSlottingCandidateSetId).isEqualTo(expectedCandidateSetId)
        }
    }
}

internal fun CarouselComponent.brandTokens(): Set<String> = tiles.mapNotNullToSet { tile ->
    tile.productWithBrandInfoTile?.brand?.token
        ?: tile.productTile?.brandInfo?.token
        ?: tile.renderableProductTile?.brandInfo?.brandToken
}

internal fun CarouselComponent.titleText(): String? = title?.text ?: header_?.title

internal fun CarouselComponent.ctaLink(): String? = ctaButton?.onClick?.singleOrNull()?.navigate?.link

internal fun CarouselComponent.showsVerticalImagery(): Boolean {
    val portraitByTile = tiles.mapNotNull { tile ->
        tile.productWithBrandInfoTile?.product?.let { it.imageOrientation == ImageOrientation.PORTRAIT }
            ?: tile.productTile?.product?.let { it.imageOrientation == ImageOrientation.PORTRAIT }
            ?: tile.renderableProductTile?.let { it.media?.aspectRatio == MediaAspectRatio.PORTRAIT }
    }
    return portraitByTile.isNotEmpty() && portraitByTile.all { it }
}

internal fun CarouselComponent.brandRatingsByBrandToken(): Map<String?, String?> = tiles.brandRatingsByBrandToken()

internal fun Component.brandRatingsByBrandToken(): Map<String?, String?> = tiles().brandRatingsByBrandToken()

internal fun Component.productTokens(): List<String> = tiles().productTokens()

private fun Component.tiles(): List<Tile> = carouselComponent?.tiles ?: gridComponent?.tiles ?: listOf()

private fun List<Tile>.brandRatingsByBrandToken(): Map<String?, String?> = mapNotNull { tile ->
    tile.productWithBrandInfoTile?.brand?.let { it.token to it.avgBrandReviewRating }
        ?: tile.productTile?.brandInfo?.let { it.token to it.avgBrandReviewRating }
        ?: tile.renderableProductTile?.brandInfo?.let { brandInfo ->
            val variant = brandInfo.variant
            val rating = listOfNotNull(
                variant?.mobileAndAbove,
                variant?.tabletAndAbove,
                variant?.desktopAndAbove,
                variant?.xLargeAndAbove,
            ).firstNotNullOfOrNull { it.standard?.rating?.average }
            brandInfo.brandToken to rating
        }
}.toMap()

private fun List<Tile>.productTokens(): List<String> = mapNotNull { tile ->
    tile.productWithBrandInfoTile?.product?.product?.token
        ?: tile.productTile?.product?.product?.token
        ?: tile.renderableProductTile?.metadata?.productToken
}
