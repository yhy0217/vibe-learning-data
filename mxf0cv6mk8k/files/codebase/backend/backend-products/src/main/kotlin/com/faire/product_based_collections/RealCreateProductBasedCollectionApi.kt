package com.faire.product_based_collections

import com.faire.proto.data.ProductBasedCollection
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class RealCreateProductBasedCollectionApi @Inject internal constructor(
    private val createCollection: CreateBrandProductBasedCollection,
) : CreateProductBasedCollectionApi {
    override fun createProductBasedCollection(request: ProductBasedCollection): ProductBasedCollection {
        return createCollection.createProductBasedCollection(request)
    }
}
