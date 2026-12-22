// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.inventory

import com.faire.api.ApiException.Companion.unauthorized
import com.faire.api.requireRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapNotNullValues
import com.faire.persistence.Transactor
import com.faire.product.ProductOptionQueries
import com.faire.products.inventory.BackendInventoryServiceRouter
import com.faire.proto.data.ProductOptionInventoryQuantities
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RealProductOptionInventoryQueryableFetcher @Inject internal constructor(
    private val transactor: Transactor,
    private val inventoryServiceRouter: BackendInventoryServiceRouter,
) : ProductOptionInventoryQueryableFetcher {
    override fun getForProductOptionTokens(
        brandToken: Token<BRAND>,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, ProductOptionInventoryQuantities> {
        return transactor.callPrimaryReadOnly { session ->
            if (!ProductOptionQueries.brandOwnsAllProductOptions(session, brandToken, productOptionTokens)) {
                throw unauthorized()
            }

            inventoryServiceRouter
                .getBrandLocationQuantitiesInSession(session, productOptionTokens)
                .mapValues { (_, quantities) ->
                    ProductOptionInventoryQuantities(
                        onHandQuantity = quantities.onHand.toProto(),
                        committedQuantity = quantities.committed.toProto(),
                        availableQuantity = quantities.available.toProto(),
                    )
                }
        }
    }

    override fun getForProductOptionSkus(
        brandToken: Token<BRAND>,
        skus: Set<String>,
    ): Map<String, ProductOptionInventoryQuantities> {
        val skusToProductOptionTokens = transactor.callPrimaryReadOnly { session ->
            ProductOptionQueries.getTokensByBrandCodes(session, brandToken, skus)
        }

        val skusMatchingMultipleOptions = skusToProductOptionTokens.filter { it.value.size > 1 }
        requireRequest(skusMatchingMultipleOptions.isEmpty()) {
            "Skus match multiple product variations: ${skusMatchingMultipleOptions.keys.joinToString(",")}"
        }

        val productOptionTokensToInventories = getForProductOptionTokens(
            brandToken = brandToken,
            productOptionTokens = skusToProductOptionTokens.values.flatten().toSet(),
        )

        return skusToProductOptionTokens.mapNotNullValues { productOptionTokensToInventories[it.second.single()] }
    }
}
