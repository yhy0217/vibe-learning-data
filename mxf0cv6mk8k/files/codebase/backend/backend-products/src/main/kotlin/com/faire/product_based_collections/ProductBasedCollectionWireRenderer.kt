package com.faire.product_based_collections

import com.faire.core.cache.WireAdapter
import com.faire.persistence.ReadSession
import com.faire.proto.data.ProductBasedCollection
import com.faire.video.product_based_collections.DbProductBasedCollectionVideo
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductBasedCollectionWireRenderer @Inject constructor(
    private val wireAdapter: WireAdapter,
) {
    fun wireProductBasedCollectionWithVideos(
        session: ReadSession,
        dbProductBasedCollection: DbProductBasedCollection,
        dbProductBasedCollectionVideos: List<DbProductBasedCollectionVideo>,
        fetchItems: Boolean,
    ): ProductBasedCollection {
        val productBasedCollectionVideos = dbProductBasedCollectionVideos.map { wireAdapter.toWire(it) }

        val productBasedCollection = if (fetchItems) {
            wireAdapter.toWire(dbProductBasedCollection)
        } else {
            dbProductBasedCollection.toWireWithoutItems(wireAdapter)
        }

        return productBasedCollection.copy(productBasedCollectionVideos = productBasedCollectionVideos)
    }
}
