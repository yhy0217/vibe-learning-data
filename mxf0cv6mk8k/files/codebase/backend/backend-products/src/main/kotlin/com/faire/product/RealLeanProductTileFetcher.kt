package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireCache
import com.faire.core.cache.getBrand
import com.faire.core.cache.getProduct
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.LeanProductTile
import com.faire.scope.LegacyRenderingConfig
import com.faire.search.LeanProductTileAdapter
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_TILE)

@Singleton
internal class RealLeanProductTileFetcher @Inject constructor(
    private val leanProductTileAdapter: LeanProductTileAdapter,
    private val wireCache: WireCache,
) : LeanProductTileFetcher {
    override fun fetchLeanProductTile(productToken: Token<PRODUCT>): LeanProductTile? {
        val product = wireCache.getProduct(productToken)
        val brandToken = product.brandToken!!
        val brand = wireCache.getBrand(brandToken)

        val productTile = leanProductTileAdapter.toLeanProductTiles(
            unWiredProducts = listOf(product),
            unWiredBrandMap = mapOf(brandToken to brand),
            areProductsAlreadyEnhanced = false,
            fetchInsiderBenefitsEagerly = true,
            fetchBrandPromosEagerly = true,
            renderingConfig = LegacyRenderingConfig.DISCOVER,
            populateBrandReviewRatingInfo = false,
        )

        if (productTile.products.isEmpty()) {
            logger.error("Product $productToken was not found in LeanProductTile after call to adapter.")
        }
        if (productTile.brands.isEmpty()) {
            logger.error("Brand $brandToken was not found in LeanProductTile after call to adapter.")
        }

        return productTile.products[LegacyRenderingConfig.DISCOVER].orEmpty().singleOrNull()
    }
}
