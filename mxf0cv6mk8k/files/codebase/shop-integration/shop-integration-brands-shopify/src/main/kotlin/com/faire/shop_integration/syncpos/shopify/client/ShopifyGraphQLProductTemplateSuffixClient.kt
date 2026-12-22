package com.faire.shop_integration.syncpos.shopify.client

import com.faire.shop_integration.syncpos.PosCredentials
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGid.Type
import com.graphql.client.shopify.generated.GetProductTemplateSuffixes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.graphql.client.shopify.generated.getproducttemplatesuffixes.Product as GetProductTemplateSuffixesGraphQLProduct

internal data class ShopifyProductTemplateSuffix(
    val productExternalId: String,
    val templateSuffix: String?,
)

@Singleton
internal class ShopifyGraphQLProductTemplateSuffixClient @Inject constructor(
    private val shopifyGraphQLClient: ShopifyGraphQLClient,
) {
    fun getTemplateSuffixes(
        posCredentials: PosCredentials,
        productExternalIds: Collection<String>,
    ): List<ShopifyProductTemplateSuffix> {
        require(productExternalIds.isNotEmpty()) {
            "productExternalIds must not be empty"
        }
        require(productExternalIds.size <= MAX_PRODUCT_IDS) {
            "productExternalIds size ${productExternalIds.size} exceeds max of $MAX_PRODUCT_IDS"
        }
        val productExternalIdByGid = productExternalIds.associateBy { productExternalId ->
            ShopifyGid.toGidString(Type.PRODUCT, productExternalId)
        }

        val result = shopifyGraphQLClient.execute(
            posCredentials = posCredentials,
            query = GetProductTemplateSuffixes(
                variables = GetProductTemplateSuffixes.Variables(
                    ids = productExternalIdByGid.keys.toList(),
                ),
            ),
        )

        return result.nodes
            .filterIsInstance<GetProductTemplateSuffixesGraphQLProduct>()
            .map { product ->
                ShopifyProductTemplateSuffix(
                    productExternalId = productExternalIdByGid.getValue(product.id),
                    templateSuffix = product.templateSuffix,
                )
            }
    }

    companion object {
        const val MAX_PRODUCT_IDS = 250
    }
}
