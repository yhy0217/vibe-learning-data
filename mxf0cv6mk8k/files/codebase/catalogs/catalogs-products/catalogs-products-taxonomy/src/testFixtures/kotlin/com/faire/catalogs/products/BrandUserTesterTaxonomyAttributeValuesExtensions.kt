package com.faire.catalogs.products

import com.faire.catalogs.products.endpoint.GetProductsVariationAttributesAction
import com.faire.catalogs.products.endpoint.UpdateProductVariationAttributesAction
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.proto.data.GetProductsVariationAttributesRequest
import com.faire.proto.data.GetProductsVariationAttributesResponse
import com.faire.proto.data.ProductVariationMapTaxonomyAttributes
import com.faire.proto.data.UpdateProductVariationAttributesRequest
import com.faire.proto.data.UpdateProductVariationAttributesResponse

fun BrandUserTester.updateProductVariationAttributes(
    productToken: Token<PRODUCT>,
    variationAttributes: List<ProductVariationMapTaxonomyAttributes>,
): UpdateProductVariationAttributesResponse {
    return action<UpdateProductVariationAttributesAction>().updateProductVariationAttributes(
        productToken = productToken,
        request = UpdateProductVariationAttributesRequest(variationAttributes),
    )
}

fun BrandUserTester.getProductsVariationAttributes(
    vararg productTokens: Token<PRODUCT>,
): GetProductsVariationAttributesResponse {
    return action<GetProductsVariationAttributesAction>().getProductsVariationAttributes(
        GetProductsVariationAttributesRequest(
            productTokens = productTokens.asList().map { it.id },
        ),
    )
}
