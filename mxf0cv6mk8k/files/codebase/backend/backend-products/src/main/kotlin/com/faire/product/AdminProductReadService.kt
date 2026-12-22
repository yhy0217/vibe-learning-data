// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireCache
import com.faire.core.cache.getBrand
import com.faire.core.cache.getProduct
import com.faire.proto.admin.AdminProductInfoResponse
import com.faire.proto.data.Brand
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class AdminProductReadService @Inject internal constructor(
    private val wireCache: WireCache,
) {

    fun fetch(productToken: Token<PRODUCT>): AdminProductInfoResponse {
        val product = wireCache.getProduct(productToken)
        val brandToken = requireNotNull(product.brandToken) { "Missing brand token missing for product $productToken" }
        val brand = wireCache.getBrand(brandToken)

        return AdminProductInfoResponse(
            product = product.toAdminProduct(),
            brand = brand.toAdminBrand(),
        )
    }
}

private fun Product.toAdminProduct(): AdminProductInfoResponse.AdminProduct {
    return AdminProductInfoResponse.AdminProduct(
        token = token,
        name = name,
        description = description,
        options = options.map { it.toAdminProductOption() },
        images = images,
        maxOptionRetailPrice = maxOptionRetailPrice,
        maxOptionWholesalePrice = maxOptionWholesalePrice,
        taxonomyType = taxonomyType,
        lifecycleState = lifecycleState,
        state = state,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}

private fun ProductOption.toAdminProductOption(): AdminProductInfoResponse.AdminProductOption {
    return AdminProductInfoResponse.AdminProductOption(
        token = token,
        images = images,
        wholesalePrice = wholesalePrice,
        retailPrice = retailPrice,
    )
}

private fun Brand.toAdminBrand(): AdminProductInfoResponse.AdminBrand {
    return AdminProductInfoResponse.AdminBrand(
        token = token,
        name = name,
        ownerUserToken = ownerUserToken,
    )
}
