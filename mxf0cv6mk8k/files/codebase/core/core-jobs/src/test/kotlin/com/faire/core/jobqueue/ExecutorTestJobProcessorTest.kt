package com.faire.core.jobqueue

import com.faire.core.executors.TestFaireExecutors
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

private class ExecutorTestJobProcessorTestMqJob : MqJob

@TagProductArea(ProductArea.JOBS)
internal class ExecutorTestJobProcessorTest {
    @Test
    fun `processJob recreates its pool after TestFaireExecutors shuts down the previous one`() {
        var lastCreatedPool: ExecutorService? = null
        val faireExecutors = mockk<TestFaireExecutors>()
        every { faireExecutors.newNonActionScopedFixedThreadPool(any(), any()) } answers {
            val pool = Executors.newFixedThreadPool(4)
            lastCreatedPool = pool
            pool
        }

        var processedCount = 0
        val handlerProvider = mockk<JobHandlerProvider<ExecutorTestJobProcessorTestMqJob>>()
        val synchronousTestJobProcessor = mockk<SynchronousTestJobProcessor>()
        every {
            synchronousTestJobProcessor.processJob(any<ExecutorTestJobProcessorTestMqJob>(), handlerProvider)
        } answers { processedCount++ }

        val processor = ExecutorTestJobProcessor(faireExecutors, synchronousTestJobProcessor)

        processor.processJob(ExecutorTestJobProcessorTestMqJob(), handlerProvider)
        assertThat(processedCount).isEqualTo(1)

        // Simulates what happens between two test methods that share a cached/shared Guice
        // injector: TestFaireExecutors shuts down every pool it created (via ForTestsAutoCloser,
        // or eviction of a shared fingerprint/group cache entry), while this
        // ExecutorTestJobProcessor singleton itself keeps living for the next method.
        lastCreatedPool!!.shutdown()

        // A later test method reuses the same singleton and processes another job. Before the
        // fix, submit() on the now-shutdown pool throws RejectedExecutionException, which
        // processJob() swallows -- so the job silently never runs and processedCount would stay 1.
        processor.processJob(ExecutorTestJobProcessorTestMqJob(), handlerProvider)
        assertThat(processedCount).isEqualTo(2)
    }
}
