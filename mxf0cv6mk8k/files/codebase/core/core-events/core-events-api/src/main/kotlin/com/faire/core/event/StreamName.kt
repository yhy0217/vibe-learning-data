package com.faire.core.event

import com.faire.core.env.AwsRegion
import com.faire.core.env.ServiceName

data class StreamName(val streamName: String) {
    override fun toString(): String = streamName
}

fun eventStreamName(
    eventClass: Class<out Event>,
    serviceName: ServiceName? = null,
    awsRegion: AwsRegion? = null,
): StreamName {
    val annotation = checkNotNull(eventClass.getAnnotation(EventStreamName::class.java)) {
        "Event class ${eventClass.simpleName} must be annotated with `@EventStreamName(...)`"
    }
    val intraServiceAnnotation = eventClass.getAnnotation(IntraServiceEvent::class.java)
    return if (intraServiceAnnotation != null) {
        checkNotNull(serviceName) {
            "Event class ${eventClass.simpleName} is annotated with @IntraServiceEvent but no serviceName was provided"
        }
        val scopeSegment = when (intraServiceAnnotation.scope) {
            IntraServiceEventScope.GLOBAL -> "global"
            IntraServiceEventScope.REGIONAL -> checkNotNull(awsRegion) {
                "Event class ${eventClass.simpleName} has scope REGIONAL but no awsRegion was provided"
            }.region
        }
        StreamName("${serviceName.serviceName}-$scopeSegment-${annotation.streamName}")
    } else {
        StreamName(annotation.streamName)
    }
}
