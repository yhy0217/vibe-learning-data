@file:TagProductArea(ProductArea.FAIRESYNC)

package com.faire.catalogs.products.actions.shop_integration

import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.InternalCreateProductRequest
import com.faire.catalogs.proto.InternalGetProductsForBrandRequest
import com.faire.catalogs.proto.InternalGetProductsForBrandResponse
import com.faire.catalogs.proto.InternalUnpublishProductRequest
import com.faire.catalogs.proto.InternalUpdateProductOptionPricesRequest
import com.faire.catalogs.proto.InternalUpdateProductOptionPricesRequest.InternalProductOptionPricesUpdate
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.products.DeleteProductRequest
import com.faire.proto.products.DeleteProductResponse
import com.faire.retailers.internal_service.CreateInternalProduct
import com.faire.retailers.internal_service.InternalProduct
import org.joda.time.DateTime

internal fun CatalogsRPCServiceClient.internalGetProductsForBrand(
    brandToken: Token<BRAND>,
    cursor: String? = null,
    limit: Int? = null,
    sortBy: InternalGetProductsForBrandRequest.SortBy? = null,
    updatedAtMin: DateTime? = null,
    sku: String? = null,
    productTokens: Set<String> = setOf(),
    includeDeleted: Boolean? = null,
): InternalGetProductsForBrandResponse {
    return InternalGetProductsForBrand().executeBlocking(
        InternalGetProductsForBrandRequest(
            brandToken = brandToken.id,
            limit = limit,
            cursor = cursor,
            sortBy = sortBy,
            updatedAtMin = updatedAtMin?.millis,
            sku = sku,
            productTokens = productTokens.toList(),
            includeDeleted = includeDeleted,
        ),
    )
}

internal fun CatalogsRPCServiceClient.internalCreateProduct(
    brandToken: Token<BRAND>,
    product: CreateInternalProduct,
): InternalProduct {
    return InternalCreateProduct().executeBlocking(
        InternalCreateProductRequest(
            brandToken = brandToken.id,
            product = product,
        ),
    ).product!!
}

internal fun CatalogsRPCServiceClient.internalDeleteProduct(productToken: Token<PRODUCT>): DeleteProductResponse {
    return DeleteProduct().executeBlocking(
        DeleteProductRequest(
            productToken = productToken.id,
        ),
    )
}

internal fun CatalogsRPCServiceClient.internalUnpublishProduct(productToken: Token<PRODUCT>) {
    InternalUnpublishProduct().executeBlocking(
        InternalUnpublishProductRequest(
            productToken = productToken.id,
        ),
    )
}

internal fun CatalogsRPCServiceClient.updateProductPrices(
    productToken: Token<PRODUCT>,
    optionPrices: Map<String, InternalProductOptionPricesUpdate>,
): InternalProduct {
    return InternalUpdateProductOptionPrices().executeBlocking(
        InternalUpdateProductOptionPricesRequest(
            productToken = productToken.id,
            optionPrices = optionPrices.mapKeys { it.key },
        ),
    ).product!!
}
