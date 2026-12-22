package com.faire.core.event

import com.squareup.wire.Message

/**
 * Event wrapper for Wire-generated proto payloads.
 *
 * Wire generated classes cannot implement [Event] directly, so concrete event classes should implement this
 * interface and expose the proto message via [proto].
 */
interface ProtoEvent<M : Message<M, *>> : Event {
    val proto: M
}
