package com.faire.layout_compiler.brand_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.cache.WireCache
import com.faire.enrichment.products.producers.RenderingConfigContext
import com.faire.layout.RpcBrand
import com.faire.layout.persistence.DbBrand.Companion.getBrandsByTokens
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.proto.data.BrandTile
import com.faire.proto.data.Image
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutBrandTileAdapter @Inject constructor(
    private val layoutBrandTileProducerGraph: LayoutBrandTileProducerGraph,
    private val wireCache: WireCache,
) {
    fun toBrandTiles(
        brandTokens: Set<Token<BRAND>>,
        productImagesByBrand: Map<Token<BRAND>, List<Image>> = mapOf(),
        containerStyle: BrandTile.ContainerStyle = BrandTile.ContainerStyle.DEFAULT,
        displayPage: ComponentDisplayPage,
    ): Map<Token<BRAND>, BrandTile> {
        val layoutBrands = wireCache.getBrandsByTokens(brandTokens).values
        val brandTiles = layoutBrandTileProducerGraph.produce(
            brands = layoutBrands.toList(),
            brandTokens = brandTokens,
            shouldComputeBrandRatings = true,
            containerStyle = containerStyle,
            displayPage = displayPage,
        )

        // This is temporary, until brand cat nav is modified to have smaller tiles
        return brandTiles.mapValues { (brandToken, brandTile) ->
            val productImages = productImagesByBrand[brandToken] ?: listOf()
            brandTile.copy(productImages = productImages)
        }
    }

    fun toBrandTiles(
        rpcBrands: List<RpcBrand>,
        productImagesByBrand: Map<Token<BRAND>, List<Image>> = mapOf(),
        containerStyle: BrandTile.ContainerStyle = BrandTile.ContainerStyle.DEFAULT,
        renderingConfigContext: RenderingConfigContext? = null,
        displayPage: ComponentDisplayPage,
    ): Map<Token<BRAND>, BrandTile> {
        // Note that this removes duplicates
        val brandTokens = rpcBrands.mapToSet { it.token }
        val layoutBrands = wireCache.getBrandsByTokens(brandTokens).values
        val brandTiles = layoutBrandTileProducerGraph.produce(
            brands = layoutBrands.toList(),
            brandTokens = brandTokens,
            shouldComputeBrandRatings = true,
            renderingConfigContext = renderingConfigContext,
            containerStyle = containerStyle,
            displayPage = displayPage,
        )

        val impressionIdsByBrandToken = rpcBrands.associate { it.token to it.impressionId }

        // Map from RpcBrand to BrandTile, setting impressionId from RpcBrand
        return brandTiles.mapValues { (brandToken, brandTile) ->
            val productImages = productImagesByBrand[brandToken] ?: listOf()
            brandTile.copy(
                productImages = productImages,
                // The RPC's impression ID should take precedence
                impressionId = impressionIdsByBrandToken[brandToken] ?: brandTile.impressionId,
            )
        }
    }
}
