package com.faire.core.jobqueue

import com.faire.common.Randoms
import com.faire.core.jobqueue.amazonsqs.AmazonSqsConsumer
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.jobqueue.amazonsqs.JobsDynamicConfigProvider
import com.faire.core.jobqueue.amazonsqs.metrics.MessageHandlerHitsMetric
import com.faire.core.jobqueue.amazonsqs.metrics.RootWorkloadMessageHandlerHitsMetric
import com.faire.core.jobqueue.amazonsqs.metrics.RootWorkloadMessageHandlerHitsMetric.Labels
import com.faire.core.jobqueue.amazonsqs.metrics.RootWorkloadMessageHandlerHitsMetric.ParentOperationType
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.RootWorkloadAttribution.RootType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import com.google.common.util.concurrent.MoreExecutors
import com.google.gson.Gson
import io.mockk.every
import io.mockk.mockk
import io.opentracing.mock.MockTracer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import software.amazon.awssdk.services.sqs.model.Message
import software.amazon.awssdk.services.sqs.model.MessageAttributeValue
import software.amazon.awssdk.services.sqs.model.MessageSystemAttributeName
import java.time.Duration

private const val QUEUE_NAME = "sample-backfill-queue"
private const val QUEUE_URL = "https://sqs.us-east-1.amazonaws.com/000000000000/$QUEUE_NAME"
private const val BACKFILL_NAME = "com.faire.test.SampleBackfill"
private const val BACKFILL_ROOT_OP_ID = "$BACKFILL_NAME::60488"
private const val MAX_ATTEMPTS = 3
private const val PIPELINE_WORKLOAD = "af3:insider_scoring.publish_coverage"
private const val PIPELINE_ROOT_OP_ID = "$PIPELINE_WORKLOAD::scheduled__2026-12-09T00:00:00+00:00"
private const val PIPELINE_PARENT_OP_ID = "publish_coverage.1"
private const val PIPELINE_PARENT_OP_TYPE = "ds.task"
private const val PIPELINE_RAW_JSON_BODY = """{"retailer_tokens":["r_1","r_2"],"region":"nam"}"""

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.JOBS)
internal class AmazonSqsConsumerBackfillMetricsTest {
    private val clock = TestClock()
    private val gson = Gson()

    private val jobHandlerScopedRunner = mockk<JobHandlerScopedRunner>(relaxed = true) {
        every {
            runWithContextSeed(any<MqJob>(), any(), any(), any(), any<() -> JobRun>())
        } answers {
            lastArg<() -> JobRun>().invoke()
        }
    }

    @ParameterizedTest
    @MethodSource("nonBackfillRootOperationTypes")
    fun `emits nothing for non-backfill traffic`(rootOperationType: String?) {
        handle(rootOperationType = rootOperationType, parentOperationType = LoggingMdc.OPT_HTTP)

        assertThatMetric(RootWorkloadMessageHandlerHitsMetric).withAnyLabels().recordedNoMetrics()
        assertThatMetric(MessageHandlerHitsMetric)
            .withLabelsFrom(ProductArea.JOBS)
            .withLabels(
                MessageHandlerHitsMetric.Labels.RESOURCE_NAME withValue QUEUE_NAME,
                MessageHandlerHitsMetric.Labels.QUEUE_NAME withValue QUEUE_NAME,
                MessageHandlerHitsMetric.Labels.JOB_NAME withValue SampleBackfillJobHandler::class.qualifiedName!!,
                MessageHandlerHitsMetric.Labels.ERROR withValue false,
                MessageHandlerHitsMetric.Labels.ERROR_TYPE withValue MessageHandlerHitsMetric.ErrorTypeLabel.UNKNOWN,
                MessageHandlerHitsMetric.Labels.JOB_STATE withValue RunState.DONE,
                MessageHandlerHitsMetric.Labels.QUEUE_PRIORITY withValue JobPriority.DEFAULT,
            )
            .hasCountOf(1)
    }

    @ParameterizedTest
    @MethodSource("blankRootOperationIds")
    fun `emits nothing when backfill root operation id is missing or blank`(rootOperationId: String?) {
        handle(rootOperationId = rootOperationId)

        assertThatMetric(RootWorkloadMessageHandlerHitsMetric).withAnyLabels().recordedNoMetrics()
    }

    @ParameterizedTest
    @MethodSource("jobStates")
    fun `records backfill hits across job states`(jobRun: JobRun, expectedState: RunState) {
        handle(handlerResult = jobRun)

        assertRootWorkloadHits(BACKFILL_NAME, ParentOperationType.BACKFILL, expectedState)
    }

    @Test
    fun `records aborted state when backfill job exhausts retry attempts and dead-letters`() {
        handle(handlerResult = JobRun.retry("transient failure"), attempt = MAX_ATTEMPTS)

        assertRootWorkloadHits(BACKFILL_NAME, ParentOperationType.BACKFILL, RunState.ABORTED)
    }

    @ParameterizedTest
    @MethodSource("parentOperationTypes")
    fun `normalizes parent_operation_type to bounded enum values`(
        rawParentOperationType: String?,
        expectedParentOperationType: ParentOperationType,
    ) {
        handle(parentOperationType = rawParentOperationType)

        assertRootWorkloadHits(BACKFILL_NAME, expectedParentOperationType, RunState.DONE)
    }

    @ParameterizedTest
    @MethodSource("backfillNameNormalizations")
    fun `normalizes backfill name consistently with write footprint metrics`(
        rawRootOperationId: String,
        expectedBackfillName: String,
    ) {
        handle(rootOperationId = rawRootOperationId)

        assertRootWorkloadHits(expectedBackfillName, ParentOperationType.BACKFILL, RunState.DONE)
    }

    @Test
    fun `records backfill hits for high-priority synchronous queues even after handler mdc cleanup`() {
        handle(parentOperationType = "event.process", highPriority = true)

        assertRootWorkloadHits(BACKFILL_NAME, ParentOperationType.EVENT_PROCESS, RunState.DONE)
    }

    @Test
    fun `restores root and parent operation attributes for raw analytics pipeline json payloads`() {
        val handlerMdc = handle(
            rootOperationType = LoggingMdc.OPT_ANALYTICS_PIPELINE,
            rootOperationId = PIPELINE_ROOT_OP_ID,
            parentOperationId = PIPELINE_PARENT_OP_ID,
            parentOperationType = PIPELINE_PARENT_OP_TYPE,
            body = PIPELINE_RAW_JSON_BODY,
        )

        assertThat(handlerMdc).containsAllEntriesOf(
            mapOf(
                LoggingMdc.ROOT_OPERATION_ID_KEY to PIPELINE_ROOT_OP_ID,
                LoggingMdc.ROOT_OPERATION_TYPE_KEY to LoggingMdc.OPT_ANALYTICS_PIPELINE,
                LoggingMdc.PARENT_OPERATION_ID_KEY to PIPELINE_PARENT_OP_ID,
                LoggingMdc.PARENT_OPERATION_TYPE_KEY to PIPELINE_PARENT_OP_TYPE,
            ),
        )
        assertRootWorkloadHits(PIPELINE_WORKLOAD, ParentOperationType.OTHER, RunState.DONE, RootType.ANALYTICS_PIPELINE)
    }

    @Test
    fun `starts a new root for raw analytics pipeline json payloads without root attributes`() {
        val handlerMdc = handle(
            rootOperationType = null,
            rootOperationId = null,
            parentOperationType = null,
            body = PIPELINE_RAW_JSON_BODY,
        )

        assertThat(handlerMdc[LoggingMdc.ROOT_OPERATION_TYPE_KEY]).isEqualTo(AmazonSqsConsumer.OPT_MESSAGE_HANDLER)
        assertThatMetric(RootWorkloadMessageHandlerHitsMetric).withAnyLabels().recordedNoMetrics()
    }

    private fun handle(
        rootOperationType: String? = LoggingMdc.OPT_BACKFILL,
        rootOperationId: String? = BACKFILL_ROOT_OP_ID,
        parentOperationType: String? = LoggingMdc.OPT_BACKFILL,
        parentOperationId: String? = null,
        body: String = gson.toJson(SampleBackfillJob()),
        handlerResult: JobRun = JobRun.done(),
        attempt: Int = 1,
        highPriority: Boolean = false,
    ): Map<String, String> {
        val dynamicConfigProvider = mockk<JobsDynamicConfigProvider>(relaxed = true) {
            every { isQueueHighPriority(QUEUE_NAME) } returns highPriority
            every { isJobDisabled(any()) } returns false
            every { getJobTimeoutSeconds(QUEUE_NAME) } returns 0L
        }
        val config = AmazonSqsQueueConfig(
            queueName = QUEUE_NAME,
            jobClass = SampleBackfillJob::class.java,
            handlerClass = SampleBackfillJobHandler::class.java,
            maxAttempts = MAX_ATTEMPTS,
        ).apply { queueUrl = QUEUE_URL }
        val handler = SampleBackfillJobHandler(handlerResult)
        val consumer = AmazonSqsConsumer(
            sqsClient = mockk(relaxed = true),
            gson = gson,
            tracer = MockTracer(),
            randoms = mockk<Randoms>(relaxed = true),
            jobsDynamicConfigProvider = dynamicConfigProvider,
            jobTicketMaster = mockk(relaxed = true),
            config = config,
            handlerProvider = handler.asProvider(),
            decoders = mutableMapOf(),
            s3JobUploader = mockk(relaxed = true),
            clock = clock,
            workerExecutor = MoreExecutors.newDirectExecutorService(),
            jobHandlerScopedRunner = jobHandlerScopedRunner,
            messageDeleter = mockk(relaxed = true),
            leaseExtender = mockk(relaxed = true),
            settings = mockk(relaxed = true),
            invariantFactory = mockk(relaxed = true),
        )
        val attributes = listOfNotNull(
            rootOperationType?.let { JobPublisher.ROOT_OPERATION_TYPE_HEADER_NAME to stringAttr(it) },
            rootOperationId?.let { JobPublisher.ROOT_OPERATION_ID_HEADER_NAME to stringAttr(it) },
            parentOperationType?.let { JobPublisher.PARENT_OPERATION_TYPE_HEADER_NAME to stringAttr(it) },
            parentOperationId?.let { JobPublisher.PARENT_OPERATION_ID_HEADER_NAME to stringAttr(it) },
        ).toMap()
        val message = Message.builder()
            .messageId("msg-1")
            .receiptHandle("receipt-1")
            .body(body)
            .attributes(
                mapOf(
                    MessageSystemAttributeName.APPROXIMATE_RECEIVE_COUNT to attempt.toString(),
                    MessageSystemAttributeName.SENT_TIMESTAMP to clock.currentTimeMillis().toString(),
                ),
            )
            .messageAttributes(attributes)
            .build()
        consumer.handleMessage(message, clock.createStopwatch())
        return handler.mdc
    }

    private fun assertRootWorkloadHits(
        workload: String,
        parentOperationType: ParentOperationType,
        jobState: RunState,
        rootType: RootType = RootType.BACKFILL,
    ) {
        assertThatMetric(RootWorkloadMessageHandlerHitsMetric)
            .withLabelsFrom(ProductArea.JOBS)
            .withLabels(
                Labels.QUEUE_NAME withValue QUEUE_NAME,
                Labels.ROOT_TYPE withValue rootType,
                Labels.WORKLOAD withValue workload,
                Labels.PARENT_OPERATION_TYPE withValue parentOperationType,
                Labels.JOB_STATE withValue jobState,
            )
            .hasCountOf(1)
    }

    private fun stringAttr(value: String): MessageAttributeValue =
        MessageAttributeValue.builder().dataType("String").stringValue(value).build()

    private class SampleBackfillJob : MqJob

    @TagProductArea(ProductArea.JOBS)
    private class SampleBackfillJobHandler(
        private val result: JobRun,
    ) : JobHandler<SampleBackfillJob> {
        var mdc: Map<String, String> = mapOf()

        override fun handle(job: SampleBackfillJob): JobRun {
            mdc = LoggingMdc.saveLoggingContext().contextMap.orEmpty()
            return result
        }
    }

    companion object {
        @JvmStatic
        fun nonBackfillRootOperationTypes(): List<Arguments> = listOf(
            null,
            "",
            LoggingMdc.OPT_HTTP,
            LoggingMdc.OPT_GRPC,
            "event.process",
            AmazonSqsConsumer.OPT_MESSAGE_HANDLER,
            "backfill",
        ).map(Arguments::of)

        @JvmStatic
        fun blankRootOperationIds(): List<Arguments> = listOf(
            null,
            "",
            "   ",
            "::60488",
            "   ::60488",
        ).map(Arguments::of)

        @JvmStatic
        fun jobStates(): List<Arguments> = listOf(
            Arguments.of(JobRun.done(), RunState.DONE),
            Arguments.of(JobRun.retry("retry later"), RunState.RETRY),
            Arguments.of(JobRun.abort("permanent failure"), RunState.ABORTED),
            Arguments.of(JobRun.skip("skipped"), RunState.SKIPPED),
            Arguments.of(JobRun.tryLater("not ready", duration = Duration.ofSeconds(5)), RunState.NOT_READY),
        )

        @JvmStatic
        fun parentOperationTypes(): List<Arguments> = listOf(
            Arguments.of(LoggingMdc.OPT_BACKFILL, ParentOperationType.BACKFILL),
            Arguments.of("event.process", ParentOperationType.EVENT_PROCESS),
            Arguments.of(AmazonSqsConsumer.OPT_MESSAGE_HANDLER, ParentOperationType.MESSAGE_HANDLER),
            Arguments.of(LoggingMdc.OPT_HTTP, ParentOperationType.HTTP_HANDLER),
            Arguments.of(LoggingMdc.OPT_GRPC, ParentOperationType.GRPC_HANDLER),
            Arguments.of("event.retry", ParentOperationType.OTHER),
            Arguments.of("task.run", ParentOperationType.OTHER),
            Arguments.of("custom.unbounded.op.12345", ParentOperationType.OTHER),
            Arguments.of("", ParentOperationType.OTHER),
            Arguments.of(null, ParentOperationType.OTHER),
        )

        @JvmStatic
        fun backfillNameNormalizations(): List<Arguments> = listOf(
            Arguments.of(BACKFILL_ROOT_OP_ID, BACKFILL_NAME),
            Arguments.of(BACKFILL_NAME, BACKFILL_NAME),
            Arguments.of("  $BACKFILL_NAME :: 60488  ", BACKFILL_NAME),
            Arguments.of("$BACKFILL_NAME::60488::extra", BACKFILL_NAME),
        )
    }
}
