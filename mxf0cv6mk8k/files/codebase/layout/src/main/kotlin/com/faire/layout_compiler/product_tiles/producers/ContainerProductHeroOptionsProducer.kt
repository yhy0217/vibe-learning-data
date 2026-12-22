package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.enrichment.products.PreserveHeroOptionOnPdpResolver
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

/** What a tile's hero image tells the product page about the option the shopper was looking at. */
data class ProductHeroOption(
    val selectedProductOptionToken: String,
)

/**
 * Search's hero-option preservation. When a tile has no default option, matches its final hero to one of the
 * product's options, so the product page can open on it. Control infers the option but does not pass it on; treatment
 * passes it on. Only products whose hero matched an option get an entry, matched by [ProductHeroOptionMatcher].
 *
 * It runs per container because it needs the container's final hero and its policy, neither of which exist when
 * tiles are enriched once for the page. Only containers whose policy uses the search hero option are eligible.
 */
@Singleton
class ContainerProductHeroOptionsProducer @Inject internal constructor(
    private val preserveHeroOptionOnPdpResolver: PreserveHeroOptionOnPdpResolver,
) : Producer {
    @Produces
    fun produces(
        containers: Map<ContainerKey, ProductTileContainerData>,
        bestImages: Map<ContainerKey, Map<Token<PRODUCT>, ProductTileData.Image>>,
        sessionData: SessionData,
    ): Map<ContainerKey, Map<Token<PRODUCT>, ProductHeroOption>> {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData)

        return containers.mapValues { (containerKey, container) ->
            container.tiles.mapNotNull { tile ->
                val product = tile.product ?: return@mapNotNull null
                val productToken = product.token?.toToken<PRODUCT>() ?: return@mapNotNull null
                if (tile.selectedProductOptionToken != null) return@mapNotNull null
                val decision = preserveHeroOptionOnPdpResolver.resolve(
                    isEligible = container.configuration.productTilePolicy.usePreserveHeroOption,
                    retailerSessionData = retailerSessionData,
                    optionCount = tile.optionImages.size,
                )
                val matchedOptionToken = bestImages[containerKey]?.get(productToken)
                    ?.takeIf { decision.inferSelectedOptionFromHero }
                    ?.let { hero -> ProductHeroOptionMatcher.matchingOptionToken(tile, hero) }
                preserveHeroOptionOnPdpResolver.recordOutcome(
                    decision = decision,
                    container = container.configuration.productTilePolicy.productSurfaceContainer,
                    inferredHeroOptionMatch = matchedOptionToken != null,
                )

                matchedOptionToken?.let { optionToken ->
                    productToken to ProductHeroOption(selectedProductOptionToken = optionToken)
                }
            }.toMap()
        }
    }
}
