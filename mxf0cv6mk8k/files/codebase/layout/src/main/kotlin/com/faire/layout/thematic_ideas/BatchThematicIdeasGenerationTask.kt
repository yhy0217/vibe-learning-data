package com.faire.layout.thematic_ideas

import com.faire.core.env.AwsRegion
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
class BatchThematicIdeasGenerationTask @Inject internal constructor(
    private val jobPublisher: JobPublisher,
    private val awsRegion: AwsRegion,
) : Task {
    override fun doWork() {
        if (!awsRegion.isPrimaryRegion) {
            return
        }
        jobPublisher.publish(BatchThematicIdeasGenerationJob())
    }
}
