package com.faire.product_catalogs

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.product.DbBackendProduct
import com.faire.product.ProductLifecycleStateChangeListener
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.PRODUCTS)
@Singleton
internal class CleanUpCatalogsOnDeletedProductLifecycleStateChangeListener @Inject constructor(
    private val jobPublisher: JobPublisher,
) : ProductLifecycleStateChangeListener {
    override fun onProductDeleted(session: WriteSession, dbProduct: DbBackendProduct) {
        jobPublisher.publish(
            CleanUpCatalogsOnDeletedProductJob(
                brandToken = dbProduct.brandToken,
                productIds = listOf(dbProduct.id),
            ),
        )
    }
}
