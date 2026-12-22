package com.faire.core.event

import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.LogLevel
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.logging.tags
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okio.ByteString.Companion.decodeBase64
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type

private val logger = Logger.getLogger(ProductArea.EVENTS)

/**
 * This job handler retries kinesis events that have exceeded their maximum retries in kinesis.
 */
@Singleton
@TagProductArea(ProductArea.EVENTS)
internal class KinesisEventRetryJobHandler @Inject constructor(
    private val consumerConfigs: EventConsumerConfigs,
    private val allEventConsumers: AllEventConsumers,
    private val gson: Gson,
    private val eventRetryExecutor: EventRetryExecutor,
) : JobHandler<EventRetryJob> {

    override fun handle(job: EventRetryJob): JobRun {
        val consumerProviders = allEventConsumers[job.streamName]
        if (consumerProviders.isEmpty()) {
            logger.warn("Could not find registered consumer for stream ${job.streamName} with name: ${job.consumerName}")
            return JobRun.skip()
        }

        /**
         * Check [EventConsumerConfigs] for how we check and resolve conflicts between different consumer configs.
         */
        val streamName = consumerProviders.streamName
        val eventClass = consumerConfigs.getEventClass(consumerProviders)

        val consumers = eventRetryExecutor.resolveConsumers(
            streamName = streamName,
            consumerName = job.consumerName,
        )

        if (consumers.isEmpty()) {
            return JobRun.skip()
        }

        /** A type like EventWrapper<MyEvent> for deserializing */
        val eventWrapperType = object : ParameterizedType {
            override fun getRawType(): Type = EventWrapper::class.java
            override fun getOwnerType(): Type? = null
            override fun getActualTypeArguments(): Array<Type> = arrayOf(eventClass)
        }

        val eventWrapper = try {
            val jsonEventWrapper = job.eventWrapperBase64.decodeBase64()!!.utf8()
            gson.fromJson<EventWrapper<Event>>(jsonEventWrapper, eventWrapperType)
        } catch (exception: Exception) {
            return JobRun.abort(
                "Failed to deserialize event of type ${eventClass.simpleName} from: ${job.eventWrapperBase64}",
                exception,
            )
        }

        val success = eventRetryExecutor.executeConsumers(
            consumers = consumers,
            eventWrapper = eventWrapper,
            streamName = streamName,
            consumerName = job.consumerName,
        )

        return if (success) {
            JobRun.done()
        } else {
            JobRun.tryLater("A Kinesis consumer failed, retrying")
        }
    }

    override fun onDeadLettered(
        job: EventRetryJob,
        jobRun: JobRun,
        defaultMetricTags: JobHandler.DeadLetterMetricTags,
    ): JobHandler.DeadLetterMetricTags {
        val consumers = allEventConsumers[job.streamName]
        val consumerClass = if (job.consumerName != null) {
            EventConsumerNameResolver.resolve(consumers, job.consumerName)
                .firstOrNull()
                ?.consumerType
        } else {
            null
        }

        val consumerProductArea = consumerClass?.let { allEventConsumers.getProductAreaForConsumer(it.kotlin) }
        val consumerProductAreaTags = consumerProductArea?.tags ?: mapOf()

        logger.log(
            LogLevel.ERROR,
            jobRun.cause,
            mapOf(
                EventMetricLabels.TAG_EVENT_CONSUMER to job.consumerName.toString(),
            ) + consumerProductAreaTags,
            "All Kinesis event retries failed",
        )

        return defaultMetricTags.copy(
            productArea = consumerProductArea ?: defaultMetricTags.productArea,
            identifier = job.streamName.streamName,
        )
    }
}
