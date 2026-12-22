package com.faire.carts.issues

import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.Event
import com.faire.core.event.EventStreamName
import com.faire.localization.LocaleKey
import org.joda.time.DateTime

@EventStreamName("recalculate-cart-item-issues")
internal data class RecalculateCartItemIssuesEvent(
    val cartItemToken: Token<CART_ITEM>,
    val cartToken: Token<CART>,
    // Token of the entity which had a field changed that could affect cartItemIssues
    val triggeringEntityToken: Token<*>,
    val triggeringEntityVersion: Long,
    val localeKey: LocaleKey,
    val localeSourceVersion: Long,
    val retryCount: Int = 0,
    val originalCreationTime: DateTime?,
    val additionalBatchKey: String = "",
    val attribution: List<CartItemIssueAttribution> = listOf(),
) : Event {
    override fun shardingKey(): String = cartToken.id

    fun origins(): List<CartItemIssueAttribution> = attribution.ifEmpty {
        val scope = if (triggeringEntityToken.type() == PRODUCT_OPTION) {
            CartItemIssueLookupScope.UNKNOWN
        } else {
            CartItemIssueLookupScope.OTHER_DIRECT_ENTITY
        }
        listOf(CartItemIssueAttribution(CartItemIssueOrigin(CartItemIssueTriggerSource.OTHER, scope), 1.0))
    }
}
