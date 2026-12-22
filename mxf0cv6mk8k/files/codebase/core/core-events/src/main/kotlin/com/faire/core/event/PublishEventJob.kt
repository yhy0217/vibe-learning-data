package com.faire.core.event

import com.faire.core.event.metrics.EventProducerDelayFromPublishToJob
import com.faire.core.event.metrics.EventProducerDelayFromPublishToJob.Labels
import com.faire.core.jobqueue.AlwaysRunInTests
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.seedMap
import com.faire.core.time.Clock
import com.faire.localization.LocaleKey
import com.google.gson.Gson
import com.google.inject.Key
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okio.ByteString.Companion.decodeBase64
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type
import kotlin.reflect.full.findAnnotation

@AlwaysRunInTests(
    "Service to service events are critical to the system and should always be consumed in tests.",
)
data class PublishEventJob(
    val streamName: StreamName,
    // EventWrapper, serialized and encoded in base64
    val eventWrapperBase64: String,
) : MqJob {
    override fun seedMap(): Map<Key<*>, Any> {
        return LocaleKey.ENGLISH.seedMap()
    }
}

/**
 * The job handler responsible for ensuring service to service events created in a DB transaction are sent if and only
 * if the transaction succeeds.
 */
@Singleton
@TagProductArea(ProductArea.EVENTS)
class PublishEventJobHandler @Inject internal constructor(
    private val clock: Clock,
    private val streamNameClassMap: Map<StreamName, Class<out Event>>,
    private val eventBus: EventBus,
    private val gson: Gson,
) : EventBusPublishingJobHandlerBase<PublishEventJob>() {
    override fun handle(job: PublishEventJob): JobRun {
        val eventClass = streamNameClassMap.getValue(job.streamName)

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

        val delaySincePublish = clock.currentTimeMillis() - eventWrapper.published_at.millis

        EventProducerDelayFromPublishToJob.record(
            delaySincePublish,
            Labels.STREAM_NAME withValue job.streamName.streamName,
        )

        eventBus.publish(
            job.streamName,
            eventWrapper,
        )

        return JobRun.done()
    }

    override fun getProductArea(job: PublishEventJob): ProductArea? {
        val klass = streamNameClassMap[job.streamName]?.kotlin ?: return null
        return klass.findAnnotation<TagProductArea>()?.area
    }

    override fun getIdentifier(job: PublishEventJob): String {
        return job.streamName.streamName
    }
}
