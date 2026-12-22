package com.faire.shop_integration.syncpos.shopify.client

import com.faire.shop_integration.syncpos.PosCredentials
import com.graphql.client.shopify.generated.CreateCollection
import com.graphql.client.shopify.generated.DeleteCollection
import com.graphql.client.shopify.generated.GetCollection
import com.graphql.client.shopify.generated.GetCollections
import com.graphql.client.shopify.generated.GetProductsInCollectionPaginated
import com.graphql.client.shopify.generated.inputs.CollectionDeleteInput
import com.graphql.client.shopify.generated.inputs.CollectionInput
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.graphql.client.shopify.generated.createcollection.CollectionCreatePayload as CreateCollectionGraphQLCollectionCreatePayload
import com.graphql.client.shopify.generated.getcollections.Collection as GetCollectionsGraphQLCollection
import com.graphql.client.shopify.generated.getproductsincollectionpaginated.ProductConnection as GetProductsInCollectionPaginatedGraphQLProductConnection

@Singleton
internal class ShopifyGraphQLCollectionClient @Inject internal constructor(
    private val shopifyGraphQLClient: ShopifyGraphQLClient,
) {
    fun getCollectionId(posCredentials: PosCredentials, collectionId: String): String? {
        val result = shopifyGraphQLClient.execute(
            posCredentials = posCredentials,
            query = GetCollection(
                variables = GetCollection.Variables(
                    id = collectionId,
                ),
            ),
        )

        return result.collection?.id
    }

    fun getCollectionByQuery(
        posCredentials: PosCredentials,
        query: ShopifySearchQuery,
    ): GetCollectionsGraphQLCollection? {
        val result = shopifyGraphQLClient.execute(
            posCredentials = posCredentials,
            query = GetCollections(
                variables = GetCollections.Variables(
                    query = query.toString(),
                ),
            ),
        )

        return result.collections.edges.firstOrNull()?.node
    }

    fun createCollection(
        posCredentials: PosCredentials,
        collectionInput: CollectionInput,
    ):
        CreateCollectionGraphQLCollectionCreatePayload? {
        val result = shopifyGraphQLClient.execute(
            posCredentials = posCredentials,
            query = CreateCollection(
                variables = CreateCollection.Variables(
                    collection = collectionInput,
                ),
            ),
        )

        return result.collectionCreate
    }

    fun deleteCollection(posCredentials: PosCredentials, collectionId: String) {
        shopifyGraphQLClient.execute(
            posCredentials = posCredentials,
            query = DeleteCollection(
                variables = DeleteCollection.Variables(
                    input = CollectionDeleteInput(
                        id = collectionId,
                    ),
                ),
            ),
        )
    }

    fun getProductsInCollectionPaginated(
        posCredentials: PosCredentials,
        collectionId: String,
        numProductsToGet: Int,
        after: String? = null,
        publicationId: String? = null,
    ): GetProductsInCollectionPaginatedGraphQLProductConnection? {
        val result = shopifyGraphQLClient.execute(
            posCredentials = posCredentials,
            query = GetProductsInCollectionPaginated(
                variables = GetProductsInCollectionPaginated.Variables(
                    collectionId = collectionId,
                    first = numProductsToGet,
                    after = after,
                    requestPublishedOnPublication = publicationId != null,
                    publicationId = publicationId
                        ?: ShopifyGid.UNUSED_PUBLICATION_GID_FOR_SKIPPED_GRAPHQL_FIELD,
                ),
            ),
        )

        return result.collection?.products
    }
}
