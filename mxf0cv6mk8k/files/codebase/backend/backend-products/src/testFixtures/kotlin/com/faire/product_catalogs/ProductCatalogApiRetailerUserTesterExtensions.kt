package com.faire.product_catalogs

import com.faire.proto.data.ProductCatalogsResponse
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.users.RetailerUserTester

fun RetailerUserTester.getProductCatalog(
    token: String,
    productSurfaceContainer: ProductSurfaceContainer? = null,
    productContainerVariant: ProductContainerVariant? = null,
): ProductCatalogsResponse {
    return api<ProductCatalogApi>().getProductCatalog(token, productSurfaceContainer, productContainerVariant)
}
