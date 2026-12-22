package com.faire.layout_compiler.rendering

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.enrichment.products.producers.BrandLocationLabelResolver
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.ProductTileBrandData
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.sections.BrandInfoSectionMapper
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.layout_compiler.product_tiles.rendering.qualifiers.TruncatedProductTiles
import com.faire.localization.IntegerFormatter
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.tiles.presentation.RenderableProductTileBrandInfoSection
import jakarta.inject.Inject
import jakarta.inject.Singleton

/** A tile has no brand info section when its container's policy hides it or its brand is not in `brandsByToken`. */
@Singleton
internal class RenderableProductTileBrandInfoProducer @Inject constructor(
    private val moneyFormatter: MoneyFormatter,
    private val stringTranslator: StringTranslator,
    private val integerFormatter: IntegerFormatter,
    private val brandLocationLabelResolver: BrandLocationLabelResolver,
) : Producer {
    @Produces
    fun produces(
        containers: Map<ContainerKey, ProductTileContainerData>,
        @TruncatedProductTiles tiles: Map<ContainerKey, List<ProductTileData>>,
        brandsByToken: Map<Token<BRAND>, ProductTileBrandData>,
    ): Map<ContainerKey, Map<String, RenderableProductTileBrandInfoSection?>> {
        return ContainerSectionRenderer.renderEach(containers, tiles) { containerKey, containerTiles ->
            val policy = containers.getValue(containerKey).configuration.productTilePolicy
            ContainerSectionRenderer.associateByImpressionId(containerTiles) { _, tile ->
                val brand = tile.product?.brandToken?.toToken<BRAND>()?.let(brandsByToken::get)
                    ?: return@associateByImpressionId null
                BrandInfoSectionMapper.map(
                    productTile = tile,
                    brand = brand,
                    policy = policy,
                    resolveLocationLabel = brandLocationLabelResolver::resolve,
                    moneyFormatter = moneyFormatter,
                    stringTranslator = stringTranslator,
                    integerFormatter = integerFormatter,
                )
            }
        }
    }
}
