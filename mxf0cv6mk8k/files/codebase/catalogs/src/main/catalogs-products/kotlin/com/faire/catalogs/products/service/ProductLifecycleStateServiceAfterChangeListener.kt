package com.faire.catalogs.products.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.products.ProductLifecycleStateChangeEvent
import com.faire.persistence.WriteSession
import com.faire.proto.data.Product

/** In-transaction logic to run after a product/option's lifecycle state has changed. */
internal interface ProductLifecycleStateServiceAfterChangeListener {
    fun afterStateChange(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        newState: Product.LifecycleState,
        actionUserContext: ProductLifecycleStateChangeEvent.ActionUserContext,
    )
}
