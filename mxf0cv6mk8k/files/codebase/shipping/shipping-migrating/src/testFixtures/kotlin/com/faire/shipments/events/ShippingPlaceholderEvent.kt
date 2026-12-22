package com.faire.shipments.events

import com.faire.core.event.VersionedEntityEvent

data class ShippingPlaceholderEvent(override val version: Long = 0) : VersionedEntityEvent {
    override fun shardingKey(): String = ""
}
