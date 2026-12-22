package com.faire.product_based_collections

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.product.DbBackendProduct
import com.faire.product.ProductLifecycleStateChangeListener
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.CORE_COLLECTIONS)
@Singleton
internal class SyncProductBasedCollectionStateLifecycleStateChangeListener @Inject constructor(
    private val jobPublisher: JobPublisher,
) : ProductLifecycleStateChangeListener {
    override fun beforeStateChange(
        session: WriteSession,
        dbProduct: DbBackendProduct,
        oldState: Product.LifecycleState,
        newState: Product.LifecycleState,
    ) {
        when (newState) {
            Product.LifecycleState.PUBLISHED -> Unit

            Product.LifecycleState.DRAFT,
            Product.LifecycleState.UNPUBLISHED,
            Product.LifecycleState.SOFT_DELETED,
            -> {
                jobPublisher.publish(SyncProductBasedCollectionJob(dbProduct.token))
            }
        }
    }
}
