package com.faire.layout.generation

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.Event
import com.faire.core.event.EventStreamName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

@EventStreamName("retailer-homepage-refresh-requested")
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
data class RetailerHomepageRefreshRequestedEvent(
    val retailerToken: Token<RETAILER>,
    val localeKey: String?,
    val priority: Priority,
    /** Epoch millis at which the homepage job should be enqueued. Null means enqueue immediately. */
    val publishAt: Long? = null,
) : Event {
    enum class Priority { NORMAL, HIGH }

    override fun shardingKey(): String = retailerToken.id
}
