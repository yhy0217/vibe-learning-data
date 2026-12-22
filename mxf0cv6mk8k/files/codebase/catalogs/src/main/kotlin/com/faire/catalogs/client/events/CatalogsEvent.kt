package com.faire.catalogs.client.events

import com.faire.core.event.ServiceEvent
import com.faire.core.gson.ExcludeFromGson

/**
 * Denotes events owned by the catalogs service.
 */
interface CatalogsEvent : ServiceEvent {
    @ExcludeFromGson
    override val owningServiceName: String
        get() = "catalogs"
}
