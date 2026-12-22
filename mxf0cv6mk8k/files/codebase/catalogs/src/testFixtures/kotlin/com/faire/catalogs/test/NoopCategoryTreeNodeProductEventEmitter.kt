package com.faire.catalogs.test

import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.test.ReplicationBasedProductBuilder.CategoryTreeNodeProductEventEmitter
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class NoopCategoryTreeNodeProductEventEmitter @Inject constructor() : CategoryTreeNodeProductEventEmitter {
    override fun emitCategoryTreeNodeProductEventsForProduct(product: ProductEvent) = Unit
}
