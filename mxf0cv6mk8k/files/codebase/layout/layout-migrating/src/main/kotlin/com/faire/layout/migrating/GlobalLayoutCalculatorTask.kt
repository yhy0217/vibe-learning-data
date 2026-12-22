package com.faire.layout.migrating

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * This task runs every day to generate layout elements that are not specific to retailers, like best
 * sellers shown to all retailers.
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
class GlobalLayoutCalculatorTask @Inject internal constructor(
    private val jobPublisher: JobPublisher,
) : Task {
    override fun doWork() {
        jobPublisher.publish(GlobalLayoutCalculatorJob())
    }
}
