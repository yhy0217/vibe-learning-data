package com.faire.layout.product_based_collections

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.layout.persistence.ProductBasedCollectionQueries
import com.faire.persistence.Transactor
import com.faire.product_based_collections.LeanProductBasedCollection
import com.faire.product_based_collections.RetailerProductBasedCollectionReadService
import com.faire.proto.data.GetProductBasedCollectionPreviewsResponse
import com.faire.proto.data.ProductBasedCollectionState.PUBLISHED
import com.faire.proto.data.RetailerProductBasedCollectionResponse
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutRetailerProductBasedCollectionReadService @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) : RetailerProductBasedCollectionReadService {
    override fun getRetailerProductBasedCollectionResponse(
        token: Token<PRODUCT_BASED_COLLECTION>,
        productSurfaceContainer: ProductSurfaceContainer?,
        productContainerVariant: ProductContainerVariant?,
        pageNumber: Int?,
        pageSize: Int?,
    ): RetailerProductBasedCollectionResponse {
        TODO("Not yet implemented")
    }

    override fun getPublishedLeanProductBasedCollection(
        productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>,
        maxProducts: Int,
    ): LeanProductBasedCollection? {
        val result = transactor.callReplicaReadOnly { session ->
            val dbProductBasedCollection = ProductBasedCollectionQueries.singleOrNullByTokenAndStates(
                session = session,
                token = productBasedCollectionToken,
                states = listOf(PUBLISHED),
            )

            dbProductBasedCollection?.let { productBasedCollection ->
                val wiredCollection = productBasedCollection.toWireWithoutItems(wireAdapter)
                val productTokens = ProductBasedCollectionQueries.getProductsByCollectionToken(
                    session = session,
                    token = productBasedCollection.token,
                    maxResults = maxProducts,
                )
                wiredCollection to productTokens
            }
        } ?: return null
        val (collection, productTokens) = result
        val collectionName = collection.name ?: return null

        return LeanProductBasedCollection(
            token = collection.token!!.toToken(),
            name = collectionName,
            unfilteredProductTokens = productTokens,
        )
    }

    override fun getFirstPublishedLeanProductBasedCollectionForProduct(
        productToken: Token<PRODUCT>,
        maxProducts: Int,
    ): LeanProductBasedCollection? {
        val result = transactor.callReplicaReadOnly { session ->
            val dbProductBasedCollection = ProductBasedCollectionQueries.getFirstOrderedCollectionContainingProduct(
                session = session,
                productToken = productToken,
            )

            dbProductBasedCollection?.let { productBasedCollection ->
                val wiredCollection = productBasedCollection.toWireWithoutItems(wireAdapter)
                val productTokens = ProductBasedCollectionQueries.getProductsByCollectionToken(
                    session = session,
                    token = productBasedCollection.token,
                    maxResults = maxProducts,
                )

                wiredCollection to productTokens
            }
        } ?: return null
        val (collection, productTokens) = result
        val collectionName = collection.name ?: return null

        return LeanProductBasedCollection(
            token = collection.token!!.toToken(),
            name = collectionName,
            unfilteredProductTokens = productTokens,
        )
    }

    override fun fetchCollectionPreviews(
        brandToken: Token<BRAND>,
        collectionTokens: List<Token<PRODUCT_BASED_COLLECTION>>,
        retailerToken: Token<RETAILER>?,
    ): GetProductBasedCollectionPreviewsResponse {
        TODO("Not yet implemented")
    }
}
