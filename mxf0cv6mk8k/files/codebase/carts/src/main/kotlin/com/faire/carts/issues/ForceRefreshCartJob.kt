package com.faire.carts.issues

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.jobqueue.MqJob
import org.joda.time.DateTime

/**
 * Recalculates cart item issues for a cart, one of its brand carts, or the given [cartItemTokens] of one brand cart.
 * A targeted refresh also takes given items whose quantity is now zero, so their pending issues are deleted.
 *
 * [cartItemTokens] and [enqueuedAt] are nullable because jobs published before they existed deserialize without them.
 */
internal data class ForceRefreshCartJob(
    val cartToken: Token<CART>,
    val brandCartToken: Token<BRAND_CART>? = null,
    val cartItemTokens: List<Token<CART_ITEM>>? = null,
    val enqueuedAt: DateTime? = null,
) : MqJob {
    init {
        require(cartItemTokens == null || brandCartToken != null) { "Targeted refreshes must set brandCartToken" }
        require(cartItemTokens == null || cartItemTokens.isNotEmpty()) { "cartItemTokens must not be empty" }
    }
}
