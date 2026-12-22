package com.faire.catalogs.products.preorder.task

import com.faire.catalogs.products.preorder.BatchExpiredProductPreorderDateJob
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Deactivates or converts preorder options/products to ats
 */
@Singleton
@TagProductArea(ProductArea.PREORDERS)
internal class ProductExpectedShipDateExpirationTask @Inject constructor(
    private val jobPublisher: JobPublisher,
) : Task {
    override fun doWork() {
        jobPublisher.publish(
            BatchExpiredProductPreorderDateJob(
                previousCursor = null,
            ),
        )
    }
}
