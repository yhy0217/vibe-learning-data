package com.faire.layout.thematic_ideas

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.layout.TestLayoutAppModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class BatchThematicIdeasGenerationTaskTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var task: BatchThematicIdeasGenerationTask

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Test
    fun `publishes the batch generation job in the primary region`() {
        task.doWork()

        assertThat(jobPublisher.publishedJobsCount<BatchThematicIdeasGenerationJob>()).isEqualTo(1)
    }
}
