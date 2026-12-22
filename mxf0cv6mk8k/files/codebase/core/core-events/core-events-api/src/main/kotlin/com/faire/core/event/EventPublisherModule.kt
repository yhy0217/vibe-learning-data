package com.faire.core.event

import com.faire.core.env.AwsRegion
import com.faire.core.env.ServiceName
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.TypeLiteral
import com.google.inject.multibindings.MapBinder

class EventPublisherModule<E : Event> private constructor(
    private val eventClass: Class<E>,
    private val serviceName: ServiceName? = null,
    private val awsRegion: AwsRegion? = null,
) : KAbstractModule() {
    override fun configure() {
        val eventStreamName = eventStreamName(eventClass, serviceName, awsRegion)
        require(!eventStreamName.streamName.startsWith("proto_")) {
            "Event @EventStreamName '${eventStreamName.streamName}' must not start with 'proto_'. " +
                "The 'proto_' prefix is reserved for use by the event infrastructure."
        }

        val handlersBinder = MapBinder.newMapBinder(
            binder(),
            object : TypeLiteral<Class<out Event>>() {},
            object : TypeLiteral<StreamName>() {},
        )
        handlersBinder.addBinding(eventClass)
            .toInstance(eventStreamName)

        val streamNameToClassBinder = MapBinder.newMapBinder(
            binder(),
            object : TypeLiteral<StreamName>() {},
            object : TypeLiteral<Class<out Event>>() {},
        )
        streamNameToClassBinder.addBinding(eventStreamName)
            .toInstance(eventClass)

        requireBinding(EventPublisher::class.java)
    }

    companion object {
        inline fun <reified E : Event> create(
            serviceName: ServiceName? = null,
            awsRegion: AwsRegion? = null,
        ): EventPublisherModule<E> = create(E::class.java, serviceName, awsRegion)

        fun <E : Event> create(
            messageClass: Class<E>,
            serviceName: ServiceName? = null,
            awsRegion: AwsRegion? = null,
        ): EventPublisherModule<E> {
            return EventPublisherModule(messageClass, serviceName, awsRegion)
        }
    }
}
