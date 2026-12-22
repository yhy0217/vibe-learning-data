package com.faire.core.event

import com.google.inject.util.Types
import org.joda.time.DateTime
import java.lang.reflect.ParameterizedType
import kotlin.jvm.java
import kotlin.reflect.KClass

/**
 * Wraps an event with metadata from when it was published.
 *
 * This does not dictate the wire format; the event bus receives this information and encodes it in any way it wants.
 */
data class EventWrapper<E : Event>(
    val event: E,
    /**
     * If this was published as the result of a change to a [PublishableEntity] this is the time the entity was updated.
     * Otherwise it is when the event was published to the event bus.
     */
    val published_at: DateTime,
    /**
     * In contrast to published_at (when the event happened), dispatched_at is when the event was sent to the event bus.
     * These are the same except for [PublishableEntity] or if the caller explicitly specifies a different published_at.
     * // TODO(mgersh): non-null
     */
    val dispatched_at: DateTime?,
    val root_operation_id: String?,
    val root_operation_type: String?,
    /** Name of the service that published the event. */
    val publisher: String?,
    /**
     * Region of the service that published the event.
     * This is nullable because some external events may not have a publisher region.
     */
    val publisher_region: String?,
    /** Logical deployment environment that published the event. */
    val publisher_environment: String? = null,
) {
    // TODO(Raf): Enable this check later to not cause backwards compatibility issues
//    init {
//      check((root_operation_id != null) == (root_operation_type != null)) { "both root values must be set together" }
//  }
}

fun KClass<out Event>.eventWrapperType(): ParameterizedType {
    return Types.newParameterizedType(EventWrapper::class.java, this.java)
}
