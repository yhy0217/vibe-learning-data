package com.faire.prepack

import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.catalogs.products.updatePrepack
import com.faire.catalogs.products.updateProductOption
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollectionItem
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * wraps interactions with catalogs for test in services that use the catalogs client for prepack operations
 */
@Singleton
class CatalogsPrepackUpdater @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
) {
    fun deletePrepackItemByDeletingProductOption(
        prepack: ProductCollection,
        prepackItemToDelete: ProductCollectionItem,
        product: Product,
    ) {
        val prepackItemsToKeep = prepack.items - prepackItemToDelete

        serviceEventFixture.updateProductOption(prepackItemToDelete.productOptionToken!!.toToken()) { productOptionEvent ->
            productOptionEvent.copy(
                lifecycleState = Product.LifecycleState.SOFT_DELETED,
                state = Product.State.DELETED,
            )
        }

        serviceEventFixture.updatePrepack(prepack.token!!.toToken()) { prepackEvent ->
            val updatedExtraDataForCatalogSync = prepackEvent.extraDataForCatalogSync?.copy(
                items = prepackItemsToKeep.map { item ->
                    ProductCollectionEvent.ItemForCatalogSync(
                        token = item.token!!.toToken(),
                        productOptionToken = item.productOptionToken!!.toToken(),
                        productToken = item.productToken!!.toToken(),
                        quantity = item.quantity!!,
                        ordering = item.ordering,
                    )
                },
            )

            val updatedDescription = prepack.copy(items = prepackItemsToKeep).generatePrepackDescription(product)
            prepackEvent.copy(
                description = updatedDescription,
                extraDataForCatalogSync = updatedExtraDataForCatalogSync,
            )
        }
    }
}
