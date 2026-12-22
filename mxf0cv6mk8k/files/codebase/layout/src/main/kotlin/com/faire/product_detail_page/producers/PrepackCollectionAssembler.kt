package com.faire.product_detail_page.producers

import com.faire.prepack.PrePackUtils
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollectionItem

/**
 * Groups the flattened, item-level prepack rows Layout replicates into one [ProductCollection] per prepack.
 *
 * Parity contract vs the monolith's `DbBackendProductCollection.toWire`: only the fields Layout replicates are
 * populated. [ProductCollection.products], [ProductCollection.productNames] and
 * [ProductCollection.productDescriptions] stay empty, and item-level product/option metadata
 * ([ProductCollectionItem.productName], [ProductCollectionItem.productOption], [ProductCollectionItem.image], ...)
 * stays unset, because they require the full `Product`/`ProductOption` protos that Layout does not build -- it
 * replicates `LayoutProduct` instead.
 *
 * Item order diverges and cannot be made to match. The monolith sorts by the product's monolith row id
 * (`DbBackendProductCollection.toWire`: `sortedByDescending { it.second.id }`), and that key does not exist in
 * Layout -- `DbProduct.id` is a transient `Id.of(0)` because the replica is keyed by token. Items are therefore
 * ordered by product token, then option token, so the repeated field at least serializes identically across runs
 * rather than inheriting replica row order. Collections are ordered by token for the same reason.
 */
internal object PrepackCollectionAssembler {
    fun toProductCollections(
        prepackData: List<PrePackUtils.DataLoader.PrepackData>,
    ): List<ProductCollection> {
        return prepackData
            .groupBy { it.collectionToken }
            .toSortedMap(compareBy { it.id })
            .map { (collectionToken, itemRows) ->
                val collection = itemRows.first()
                ProductCollection(
                    token = collectionToken.id,
                    state = collection.collectionState,
                    name = collection.collectionTranslatedName ?: collection.collectionUntranslatedName,
                    description = collection.collectionDescription,
                    type = ProductCollection.Type.PREPACK,
                    items = itemRows
                        .sortedWith(compareBy({ it.itemProductToken.id }, { it.itemProductOptionToken.id }))
                        .map { itemRow ->
                            ProductCollectionItem(
                                productToken = itemRow.itemProductToken.id,
                                productOptionToken = itemRow.itemProductOptionToken.id,
                                quantity = itemRow.itemQuantity,
                            )
                        },
                    createdAt = collection.collectionCreatedAt.millis,
                    updatedAt = collection.collectionUpdatedAt.millis,
                )
            }
    }
}
