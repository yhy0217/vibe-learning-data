package com.faire.product_based_collections

import com.faire.api.ApiException.Companion.badRequest
import com.faire.proto.data.ProductBasedCollectionPromo
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.collections.associateBy
import kotlin.collections.get

@Singleton
internal class ProductBasedCollectionPromoManagerProvider @Inject constructor(
    private val productBasedCollectionPromoManagersProvider: Provider<Set<ProductBasedCollectionPromoManager>>,
) {
    private val productBasedCollectionPromoManagers by lazy {
        productBasedCollectionPromoManagersProvider.get().associateBy { it.type }
    }

    fun getForType(
        type: ProductBasedCollectionPromo.Type?,
    ): ProductBasedCollectionPromoManager {
        return productBasedCollectionPromoManagers[type]
            ?: throw badRequest("Invalid promo type")
    }
}
