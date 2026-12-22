package com.faire.product_based_collections

import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.cache.getProductsByTokens
import com.faire.core.protos.filterWhitelistOptions
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.product_based_collections.ProductBasedCollectionSettings.LARGE_COLLECTION_PRODUCT_CACHE_THRESHOLD
import com.faire.proto.data.Product
import com.faire.proto.data.ProductBasedCollectionType
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
class ProductBasedCollectionProductsAdapter @Inject internal constructor(
    private val wireAdapter: WireAdapter,
    private val wireCache: WireCache,
    private val settings: Settings,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
) {
    fun getWiredProducts(
        session: ReadSession,
        dbProductBasedCollection: DbProductBasedCollection,
    ): List<Product> {
        return getWiredProductsFromItems(
            session = session,
            dbProductBasedCollectionType = dbProductBasedCollection.type,
            dbProductBasedCollectionItems = dbProductBasedCollection.getActiveItems().sortedBy { it.ordering },
        )
    }

    fun getWiredProductsFromItems(
        session: ReadSession,
        dbProductBasedCollectionType: ProductBasedCollectionType,
        dbProductBasedCollectionItems: List<DbProductBasedCollectionItem>,
    ): List<Product> {
        val largeCollectionProductCacheThreshold = settings.get(LARGE_COLLECTION_PRODUCT_CACHE_THRESHOLD)
        // For large collections we accept potentially stale products in order to respond within the request timeout.
        val wiredProducts = if (dbProductBasedCollectionItems.size > largeCollectionProductCacheThreshold) {
            val productTokens = dbProductBasedCollectionItems.map { it.product.token }
            val productsByToken = wireCache.getProductsByTokens(localeKeyProvider.get(), productTokens)
            productTokens.mapNotNull { productsByToken[it] }
        } else {
            wireAdapter.toWire(dbProductBasedCollectionItems.map { it.product })
        }

        return when (dbProductBasedCollectionType) {
            ProductBasedCollectionType.PRODUCT_BASED_COLLECTION_TYPE_UNKNOWN -> error("invalid ProductBasedCollectionType")
            ProductBasedCollectionType.COLLECTION -> wiredProducts
            ProductBasedCollectionType.LINE_SHEET -> dbProductBasedCollectionItems.zip(wiredProducts).map { (item, product) ->
                val whitelistProductOptions = item.getProductOptionAndPrepackOptionTokens()
                if (whitelistProductOptions.isEmpty()) product else product.filterWhitelistOptions(whitelistProductOptions)
            }
        }
    }
}
