package com.faire.events

import com.faire.core.jobqueue.MqJob
import com.faire.proto.data.EventSubscriptionType

/**
 * Represents a job that subscribes to an event.
 */
interface EventSubscriptionJob : MqJob {
    val type: EventSubscriptionType
}
