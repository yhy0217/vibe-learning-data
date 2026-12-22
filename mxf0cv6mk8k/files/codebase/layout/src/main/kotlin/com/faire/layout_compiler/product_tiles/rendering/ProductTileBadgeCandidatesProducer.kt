package com.faire.layout_compiler.product_tiles.rendering

import com.faire.badges.BadgesService
import com.faire.badges.policy.BadgeCandidates
import com.faire.common.DateTimes
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.layout_compiler.product_tiles.rendering.qualifiers.TruncatedProductTiles
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductTileBadgeCandidatesProducer @Inject constructor(
    private val badgesService: BadgesService,
) : Producer {
    @Produces
    fun produces(
        containers: Map<ContainerKey, ProductTileContainerData>,
        @TruncatedProductTiles tiles: Map<ContainerKey, List<ProductTileData>>,
    ): Map<Token<PRODUCT>, BadgeCandidates> {
        val products = buildList {
            val seenProductTokens = mutableSetOf<String>()
            for (tile in tiles.values.asSequence().flatten()) {
                val product = tile.product ?: continue
                val productToken = product.token ?: continue
                val brandToken = product.brandToken ?: continue
                if (!seenProductTokens.add(productToken)) continue // Skip if we've already populated this product's badges

                add(
                    BadgesService.Product(
                        token = productToken.toToken(),
                        brandToken = brandToken.toToken(),
                        firstPurchasableAt = product.firstPurchasableAt?.let { DateTimes.fromMillis(it) },
                        isShowroomBrandApparelProduct = null,
                        isNewBrand = BadgesService.Product.BrandAge.UNKNOWN,
                        taxonomyTypeToken = product.taxonomyTypeToken?.toToken(),
                    ),
                )
            }
        }
        if (products.isEmpty()) return mapOf()

        return badgesService.getBadgeCandidatesForProducts(
            products = products,
            badgeTypes = containers.values.flatMapTo(mutableSetOf()) { container ->
                container.configuration.productTilePolicy.badges.eligibleTypes
            },
        ).mapKeys { (productToken, _) -> productToken.toToken() }
    }
}
