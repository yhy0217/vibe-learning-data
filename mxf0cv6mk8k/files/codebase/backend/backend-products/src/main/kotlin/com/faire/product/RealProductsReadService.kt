// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireCache
import com.faire.core.cache.getProducts
import com.faire.localization.StringTranslator
import com.faire.product.BackendProductImageSelector.selectProductImage
import com.faire.proto.data.GetProductsPreviewForMessengerResponse
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.ProductPreview
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RealProductsReadService @Inject constructor(
    private val leanProductTileFetcher: LeanProductTileFetcher,
    private val wireCache: WireCache,
    private val stringTranslator: StringTranslator,
    private val productPriceProvider: ProductPriceProvider,
) : ProductsReadService {
    override fun fetchLeanProductTile(productToken: Token<PRODUCT>): LeanProductTile? =
        leanProductTileFetcher.fetchLeanProductTile(productToken)

    override fun fetchMessengerProductPreviews(
        productTokens: Set<Token<PRODUCT>>,
    ): GetProductsPreviewForMessengerResponse {
        val products = wireCache.getProducts(productTokens.map { it.id }).values
        val productPreviews = products.map { product ->
            if (product.lifecycleState == PUBLISHED) {
                val maxOptionPrice = productPriceProvider.getMaxOptionPrice(product)
                ProductPreview(
                    token = product.token,
                    name = product.name,
                    description = product.description,
                    bestImage = selectProductImage(product),
                    maxOptionWholesalePrice = maxOptionPrice?.wholesalePrice,
                    unavailable = false,
                )
            } else {
                // Return placeholder for non-published products in order to not leak non-public information.
                // Note: While it would not be a security issue for the owning brand to see their unpublished product,
                // I think it's better they see the same preview as the retailer they are corresponding with.
                ProductPreview(
                    token = product.token,
                    name = stringTranslator.get("messenger.product_unavailable.name"),
                    description = stringTranslator.get("messenger.product_unavailable.description"),
                    bestImage = null,
                    maxOptionWholesalePrice = null,
                    unavailable = true,
                )
            }
        }
        return GetProductsPreviewForMessengerResponse(
            productPreviews = productPreviews,
        )
    }
}
