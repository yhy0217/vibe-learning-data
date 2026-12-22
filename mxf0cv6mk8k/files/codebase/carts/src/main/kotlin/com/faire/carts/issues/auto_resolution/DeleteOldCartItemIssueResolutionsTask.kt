package com.faire.carts.issues.auto_resolution

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class DeleteOldCartItemIssueResolutionsTask @Inject internal constructor(
    private val jobPublisher: JobPublisher,
) : Task {
    override fun doWork() {
        jobPublisher.publish(DeleteOldCartItemIssueResolutionsJob())
    }
}
