package com.faire.core.jobqueue

import com.faire.core.jobqueue.amazonsqs.MergeIdsTestJob
import com.faire.core.jobqueue.amazonsqs.MergeIdsTestJobPreprocessor
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration

@TagProductArea(ProductArea.JOBS)
internal class JobsPendingPublishPreprocessorProviderTest {
    @Test
    fun `get - unbound preprocessor, preprocessor returns same instance`() {
        val provider = JobsPendingPublishPreprocessorProvider(mutableMapOf())

        val preprocessor = provider.get(MergeIdsTestJob::class.java)

        val jobs = listOf(
            JobWithDelay(MergeIdsTestJob(listOf(1)), Duration.ZERO),
            JobWithDelay(MergeIdsTestJob(listOf(2)), Duration.ZERO),
        )

        assertThat(preprocessor.prepublish(jobs)).isSameAs(jobs)
    }

    @Test
    fun `get - single preprocessor bound, preprocessor is returned`() {
        val boundPreprocessor = MergeIdsTestJobPreprocessor()
        val provider = JobsPendingPublishPreprocessorProvider(
            mutableMapOf(
                MergeIdsTestJob::class.java to setOf(boundPreprocessor),
            ),
        )

        val preprocessor = provider.get(MergeIdsTestJob::class.java)
        assertThat(preprocessor).isSameAs(boundPreprocessor)
    }

    @Test
    fun `get - multiple preprocessor bound, folded result is returned`() {
        val firstInsertedJob = JobWithDelay(MergeIdsTestJob(listOf(Int.MAX_VALUE)), Duration.ZERO)
        val firstInsertingPreprocessor = InsertingPreprocessor(firstInsertedJob)

        val secondInsertedJob = JobWithDelay(MergeIdsTestJob(listOf(Int.MIN_VALUE)), Duration.ZERO)
        val secondInsertingPreprocessor = InsertingPreprocessor(secondInsertedJob)

        val provider = JobsPendingPublishPreprocessorProvider(
            mutableMapOf(
                MergeIdsTestJob::class.java to setOf(secondInsertingPreprocessor, firstInsertingPreprocessor),
            ),
        )

        val preprocessor = provider.get(MergeIdsTestJob::class.java)
        assertThat(preprocessor.prepublish(listOf())).containsExactlyInAnyOrder(firstInsertedJob, secondInsertedJob)
    }

    private class InsertingPreprocessor(val insertedJob: JobWithDelay<MergeIdsTestJob>) :
        JobsPendingPublishPreprocessor<MergeIdsTestJob> {
        override fun prepublish(jobs: List<JobWithDelay<MergeIdsTestJob>>): List<JobWithDelay<MergeIdsTestJob>> {
            return jobs + insertedJob
        }
    }
}
