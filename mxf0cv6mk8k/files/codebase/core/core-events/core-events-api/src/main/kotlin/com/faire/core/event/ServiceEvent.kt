package com.faire.core.event

import com.faire.core.gson.ExcludeFromGson

/**
 * Marker interface that denotes events emitted by a specific service.
 */
interface ServiceEvent : Event {
    @ExcludeFromGson
    val owningServiceName: String
}
