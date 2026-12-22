package com.faire.product_based_collections

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.proto.data.BrandProductBasedCollectionItemsResponse
import com.faire.proto.data.BrandProductBasedCollectionResponse
import com.faire.proto.data.GetProductBasedCollectionPreviewsRequest
import com.faire.proto.data.GetProductBasedCollectionPreviewsResponse
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.ProductBasedCollection
import com.faire.proto.data.ProductBasedCollectionOrderingRequest
import com.faire.proto.data.RetailerProductBasedCollectionResponse
import com.faire.proto.data.UpdateProductBasedCollectionItemOrderingRequest
import com.faire.proto.data.UpdateProductBasedCollectionItemRequest
import com.faire.proto.data.UploadProductBasedCollectionVideoRequest
import com.faire.proto.data.UploadProductBasedCollectionVideoResponse
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.users.AbstractUserTester

fun AbstractUserTester.getBrandProductBasedCollection(
    token: Token<PRODUCT_BASED_COLLECTION>,
    fetchItems: Boolean? = true,
): BrandProductBasedCollectionResponse {
    return api<ProductBasedCollectionApi>().getBrandProductBasedCollection(token, fetchItems)
}

fun AbstractUserTester.createProductBasedCollection(
    productBasedCollection: ProductBasedCollection,
): ProductBasedCollection {
    return api<ProductBasedCollectionApi>().createProductBasedCollection(productBasedCollection)
}

fun AbstractUserTester.updateProductBasedCollection(
    productBasedCollection: ProductBasedCollection,
): ProductBasedCollection {
    return api<ProductBasedCollectionApi>().updateProductBasedCollection(productBasedCollection)
}

fun AbstractUserTester.deleteProductBasedCollection(
    token: Token<PRODUCT_BASED_COLLECTION>,
) {
    api<ProductBasedCollectionApi>().deleteProductBasedCollection(token)
}

fun AbstractUserTester.updateOrdering(
    orderingRequest: ProductBasedCollectionOrderingRequest,
) {
    api<ProductBasedCollectionApi>().updateOrderings(orderingRequest)
}

fun AbstractUserTester.uploadProductBasedCollectionVideo(
    fileName: String = "test.mp4",
    fileSizeBytes: Long? = 2_000_000L,
): UploadProductBasedCollectionVideoResponse {
    return api<ProductBasedCollectionApi>().uploadVideo(
        request = UploadProductBasedCollectionVideoRequest(
            fileName = fileName,
            fileSizeBytes = fileSizeBytes,
        ),
    )
}

fun AbstractUserTester.updateBrandProductBasedCollectionItems(
    updateRequest: UpdateProductBasedCollectionItemRequest,
    productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>,
    page: Int? = null,
    pageSize: Int? = null,
): BrandProductBasedCollectionItemsResponse {
    return api<ProductBasedCollectionApi>().updateBrandProductBasedCollectionItems(
        updateRequest = updateRequest,
        productBasedCollectionToken = productBasedCollectionToken,
        page = page,
        pageSize = pageSize,
    )
}

fun AbstractUserTester.updateBrandProductBasedCollectionItemsOrdering(
    orderingRequest: UpdateProductBasedCollectionItemOrderingRequest,
    productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>,
) {
    api<ProductBasedCollectionApi>().updateBrandProductBasedCollectionItemsOrdering(
        orderingRequest = orderingRequest,
        productBasedCollectionToken = productBasedCollectionToken,
    )
}

fun AbstractUserTester.getRetailerProductBasedCollection(
    token: Token<PRODUCT_BASED_COLLECTION>,
    productSurfaceContainer: ProductSurfaceContainer? = null,
    productContainerVariant: ProductContainerVariant? = null,
    pageNumber: Int? = null,
    pageSize: Int? = null,
): RetailerProductBasedCollectionResponse {
    return api<ProductBasedCollectionApi>().getRetailerProductBasedCollection(
        productBasedCollectionToken = token,
        productSurfaceContainer = productSurfaceContainer,
        productContainerVariant = productContainerVariant,
        pageNumber = pageNumber,
        pageSize = pageSize,
    )
}

fun AbstractUserTester.getRetailerProductBasedCollectionDisplayProductTile(
    token: Token<PRODUCT_BASED_COLLECTION>,
): LeanProductTile {
    return this.getRetailerProductBasedCollection(token)
        .productCollection!!.activeDisplayPromo!!
        .freeDisplayProduct!!.tile!!
}

fun AbstractUserTester.getProductBasedCollectionItems(
    productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>,
    page: Int? = null,
    pageSize: Int? = null,
    offset: Int? = null,
): BrandProductBasedCollectionItemsResponse {
    return api<ProductBasedCollectionApi>().getBrandProductBasedCollectionItems(
        productBasedCollectionToken = productBasedCollectionToken,
        page = page,
        pageSize = pageSize,
        offset = offset,
    )
}

fun AbstractUserTester.getProductBasedCollectionPreviews(
    brandToken: String,
    vararg tokens: Token<PRODUCT_BASED_COLLECTION>,
): GetProductBasedCollectionPreviewsResponse {
    return api<ProductBasedCollectionApi>().getProductBasedCollectionPreviews(
        request = GetProductBasedCollectionPreviewsRequest(
            brandToken = brandToken,
            productBasedCollectionTokens = tokens.map { it.id },
        ),
    )
}
