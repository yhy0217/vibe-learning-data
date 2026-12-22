package com.faire.layout.homepage.page_generation

import com.faire.core.env.AwsRegion
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Daily task to regenerate homepage elements. Also will pre-generate market homepage elements
 * before market goes active.
 *
 * Only runs in the primary region. The homepage layout jobs it kicks off are global (not
 * region-scoped), so running the task in non-primary (EU / other) regions would duplicate the
 * same refresh work. We pause it everywhere but the primary region.
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class RetailerHomepageRefreshTask @Inject internal constructor(
    private val jobPublisher: JobPublisher,
    private val awsRegion: AwsRegion,
) : Task {
    override fun doWork() {
        if (!awsRegion.isPrimaryRegion) {
            return
        }
        jobPublisher.publish(RetailerHomepageRefreshJob())
    }
}
