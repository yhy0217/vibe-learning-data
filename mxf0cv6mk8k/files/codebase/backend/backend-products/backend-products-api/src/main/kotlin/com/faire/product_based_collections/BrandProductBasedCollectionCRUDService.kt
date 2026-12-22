package com.faire.product_based_collections

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.persistence.WriteSession
import com.faire.prepack.DbBackendProductCollection
import com.faire.proto.data.BrandProductBasedCollectionItemsResponse
import com.faire.proto.data.BrandProductBasedCollectionResponse
import com.faire.proto.data.Image
import com.faire.proto.data.ProductBasedCollection
import com.faire.proto.data.ProductBasedCollectionMetadataResponse
import com.faire.proto.data.ProductBasedCollectionOrderingRequest
import com.faire.proto.data.ProductBasedCollectionPromo
import com.faire.proto.data.ProductBasedCollectionSearchResult
import com.faire.proto.data.ProductBasedCollectionSortBy
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.data.ProductBasedCollectionType
import com.faire.proto.data.ProductCollectionMetadataResponse
import com.faire.proto.data.UpdateProductBasedCollectionItemOrderingRequest
import com.faire.proto.data.UpdateProductBasedCollectionItemRequest
import com.faire.proto.data.UploadProductBasedCollectionVideoResponse

/**
 * Service for CRUD operations for brands managing their product based collections.
 */
interface BrandProductBasedCollectionCRUDService {
    fun getBrandProductBasedCollectionResponse(
        token: Token<PRODUCT_BASED_COLLECTION>,
        fetchItems: Boolean = true,
    ): BrandProductBasedCollectionResponse

    fun searchProductBasedCollection(
        brandToken: Token<BRAND>,
        query: String,
        maxResults: Int,
    ): List<ProductBasedCollectionSearchResult>

    fun updateProductBasedCollection(productBasedCollection: ProductBasedCollection): ProductBasedCollection

    fun deleteProductBasedCollection(token: Token<PRODUCT_BASED_COLLECTION>)

    fun updateOrderings(request: ProductBasedCollectionOrderingRequest)

    /**
     * Video specific actions
     */
    fun uploadVideo(fileName: String, fileSize: Long): UploadProductBasedCollectionVideoResponse

    fun deleteProductBasedCollection(session: WriteSession, productCollection: DbBackendProductCollection)

    fun getBrandProductBasedCollectionMetadata(
        type: ProductBasedCollectionType,
        brandToken: Token<BRAND>,
        state: ProductBasedCollectionState?,
        page: Int?,
        pageSize: Int?,
        throwIfNoUserSession: Boolean,
        sortBy: ProductBasedCollectionSortBy?,
        query: String?,
    ): ProductBasedCollectionMetadataResponse

    fun getBrandPublishedProductBasedCollectionMetadata(
        brandToken: Token<BRAND>,
        page: Int?,
        pageSize: Int?,
    ): ProductCollectionMetadataResponse

    fun getBrandProductBasedCollectionItemsResponse(
        token: Token<PRODUCT_BASED_COLLECTION>,
        brandToken: Token<BRAND>,
        page: Int?,
        pageSize: Int?,
        offset: Int?,
    ): BrandProductBasedCollectionItemsResponse

    fun updateBrandProductBasedCollectionItems(
        token: Token<PRODUCT_BASED_COLLECTION>,
        brandToken: Token<BRAND>,
        updateRequest: UpdateProductBasedCollectionItemRequest,
        page: Int?,
        pageSize: Int?,
    ): BrandProductBasedCollectionItemsResponse

    fun updateBrandProductBasedCollectionItemsOrdering(
        brandToken: Token<BRAND>,
        collectionToken: Token<PRODUCT_BASED_COLLECTION>,
        request: UpdateProductBasedCollectionItemOrderingRequest,
    )

    /**
     * ProductBasedCollection data class for CRUD actions.
     */
    data class ProductBasedCollectionForCRUDService(
        val token: Token<PRODUCT_BASED_COLLECTION>,
        val totalItems: Long,
        val state: ProductBasedCollectionState,
        val name: String?,
        val image: Image?,
        val brandToken: Token<BRAND>,
        val createdAt: Long,
        val updatedAt: Long,
        val productBasedCollectionPromos: List<ProductBasedCollectionPromo>,
        val description: String?,
    )
}
