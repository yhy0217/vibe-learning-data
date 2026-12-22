package com.faire.core.jobqueue

import com.faire.api.isIllegalStateException
import com.faire.core.jobqueue.amazonsqs.JobHandlerProductAreaResolver
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.JOBS)
internal class JobHandlerProductAreaResolverTest {
    @BeforeEach
    fun setup() {
        Logger.addExternalLoggerFactory(TestErrorAppender.getFactory())
        TestErrorAppender.reset()
    }

    @Test
    fun `uses class annotation when handle is unannotated`() {
        assertThat(JobHandlerProductAreaResolver.resolve(ClassAnnotatedHandler::class)).isEqualTo(ProductArea.JOBS)
    }

    @Test
    fun `uses handle method annotation over class annotation`() {
        assertThat(JobHandlerProductAreaResolver.resolve(MethodOverridesClassHandler::class)).isEqualTo(ProductArea.EVENTS)
    }

    @Test
    fun `uses handle method annotation when class is unannotated`() {
        assertThat(JobHandlerProductAreaResolver.resolve(MethodAnnotatedHandler::class)).isEqualTo(ProductArea.EVENTS)
    }

    @Test
    fun `ignores extra methods named handle when resolving class annotation`() {
        assertThat(JobHandlerProductAreaResolver.resolve(HandlerWithHandleOverload::class)).isEqualTo(ProductArea.JOBS)
        assertThat(TestErrorAppender.takeLastMessage()).isNull()
    }

    @Test
    fun `ignores extra methods named handle when resolving method annotation`() {
        assertThat(JobHandlerProductAreaResolver.resolve(MethodAnnotatedHandlerWithHandleOverload::class)).isEqualTo(ProductArea.EVENTS)
        assertThat(TestErrorAppender.takeLastMessage()).isNull()
    }

    @Test
    fun `uses the first handle annotation and slow-logs when multiple handle methods are annotated`() {
        assertThat(JobHandlerProductAreaResolver.resolve(ConflictingHandleAnnotationsHandler::class))
            .isIn(ProductArea.EVENTS, ProductArea.JOBS)
        assertThat(TestErrorAppender.takeLastMessage())
            .isEqualTo("Multiple @TagProductArea annotations found on handle methods")
    }

    @Test
    fun `errors when neither class nor handle is annotated`() {
        assertThatThrownBy { JobHandlerProductAreaResolver.resolve(UnannotatedHandler::class) }
            .isIllegalStateException(
                "No @TagProductArea annotation found on job handler: ${UnannotatedHandler::class}",
            )
    }

    private class SampleJob : MqJob

    @TagProductArea(ProductArea.JOBS)
    private class ClassAnnotatedHandler : JobHandler<SampleJob> {
        override fun handle(job: SampleJob): JobRun = JobRun.done()
    }

    @TagProductArea(ProductArea.JOBS)
    private class MethodOverridesClassHandler : JobHandler<SampleJob> {
        @TagProductArea(ProductArea.EVENTS)
        override fun handle(job: SampleJob): JobRun = JobRun.done()
    }

    private class MethodAnnotatedHandler : JobHandler<SampleJob> {
        @TagProductArea(ProductArea.EVENTS)
        override fun handle(job: SampleJob): JobRun = JobRun.done()
    }

    @TagProductArea(ProductArea.JOBS)
    private class HandlerWithHandleOverload : JobHandler<SampleJob> {
        override fun handle(job: SampleJob): JobRun = JobRun.done()

        fun handle(extra: String): String = extra
    }

    private class MethodAnnotatedHandlerWithHandleOverload : JobHandler<SampleJob> {
        @TagProductArea(ProductArea.EVENTS)
        override fun handle(job: SampleJob): JobRun = JobRun.done()

        fun handle(extra: String): String = extra
    }

    private class UnannotatedHandler : JobHandler<SampleJob> {
        override fun handle(job: SampleJob): JobRun = JobRun.done()
    }

    private class ConflictingHandleAnnotationsHandler : JobHandler<SampleJob> {
        @TagProductArea(ProductArea.EVENTS)
        override fun handle(job: SampleJob): JobRun = JobRun.done()

        @TagProductArea(ProductArea.JOBS)
        fun handle(extra: String): String = extra
    }
}
