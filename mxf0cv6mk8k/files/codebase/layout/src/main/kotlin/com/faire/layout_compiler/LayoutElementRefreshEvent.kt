package com.faire.layout_compiler

import com.faire.core.event.Event
import com.faire.core.event.EventStreamName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.LayoutElement
import org.joda.time.DateTime

/**
 * Event published when a layout element refresh is tracked in a non-primary region.
 * Consumed in the primary region to write to the database.
 */
@EventStreamName("layout-element-refresh-events")
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
data class LayoutElementRefreshEvent(
    val identifier: String,
    val displayPage: LayoutElement.DisplayPage,
    val region: String,
    val lastRefresh: DateTime,
) : Event {
    override fun shardingKey(): String = identifier
}
