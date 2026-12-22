package com.faire.layout_compiler.rendering

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.ProductTileBrandData
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.sections.ActionsSectionMapper
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.layout_compiler.product_tiles.rendering.qualifiers.TruncatedProductTiles
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.tiles.presentation.RenderableProductTileActions
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RenderableProductTileActionsProducer @Inject constructor(
    private val requestInformation: ActionScopedOptional<RequestInformation>,
) : Producer {
    @Produces
    fun produces(
        containers: Map<ContainerKey, ProductTileContainerData>,
        @TruncatedProductTiles tiles: Map<ContainerKey, List<ProductTileData>>,
        brandsByToken: Map<Token<BRAND>, ProductTileBrandData>,
    ): Map<ContainerKey, Map<String, RenderableProductTileActions?>> {
        val isMobileApp = requestInformation.getIfInScope()?.isMobileApp == true
        return ContainerSectionRenderer.renderEach(containers, tiles) { containerKey, containerTiles ->
            val actionsPolicy = containers.getValue(containerKey).configuration.productTilePolicy.actions
            ContainerSectionRenderer.associateByImpressionId(containerTiles) { _, tile ->
                val brand = tile.product?.brandToken?.let { brandsByToken[it.toToken<BRAND>()] }
                ActionsSectionMapper.map(
                    productTile = tile,
                    policy = actionsPolicy,
                    isMobileApp = isMobileApp,
                    brand = brand,
                    isFaireSourceBrand = brand?.let {
                        it.fulfilledByFaireStatus in FaireFulfillmentEligibilityChecker.FAIRE_SOURCE_STATUS_TYPES
                    },
                )
            }
        }
    }
}
