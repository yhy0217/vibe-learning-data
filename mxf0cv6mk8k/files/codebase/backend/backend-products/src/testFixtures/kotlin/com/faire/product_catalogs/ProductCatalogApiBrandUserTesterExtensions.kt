package com.faire.product_catalogs

import com.faire.proto.data.DeleteProductCatalogResponse
import com.faire.proto.data.ProductCatalogsResponse
import com.faire.proto.data.UpdateProductCatalogRequest
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.users.BrandUserTester

fun BrandUserTester.getProductCatalog(
    token: String,
    productSurfaceContainer: ProductSurfaceContainer? = null,
    productContainerVariant: ProductContainerVariant? = null,
): ProductCatalogsResponse {
    return api<ProductCatalogApi>().getProductCatalog(token, productSurfaceContainer, productContainerVariant)
}

fun BrandUserTester.createProductCatalog(
    catalogUpdateRequest: UpdateProductCatalogRequest,
): ProductCatalogsResponse {
    return api<ProductCatalogApi>().createProductCatalog(catalogUpdateRequest)
}

fun BrandUserTester.updateProductCatalog(
    token: String,
    catalogUpdateRequest: UpdateProductCatalogRequest,
): ProductCatalogsResponse {
    return api<ProductCatalogApi>().updateProductCatalog(token, catalogUpdateRequest)
}

fun BrandUserTester.deleteProductCatalog(token: String): DeleteProductCatalogResponse {
    return api<ProductCatalogApi>().delete(token)
}
