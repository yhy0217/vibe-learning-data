package com.faire.catalogs.products

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.core.event.EventStreamName
import com.faire.proto.data.Product

/**
 * Published when a product changes it's [Product.LifecycleState].
 */
@EventStreamName("product-lifecycle-state-changes")
data class ProductLifecycleStateChangeEvent(
    val brandToken: Token<BRAND>,
    val productToken: Token<PRODUCT>,
    val isCustomProduct: Boolean,
    val lifecycleState: Product.LifecycleState,
    /** The user that took this action, potentially impersonated, if known. */
    val actionUserContext: ActionUserContext,
    /** Optional gson-serialized [ProductEvent] for the same publish, for eager replica sync. */
    val productEventJson: String? = null,
) : CatalogsEvent {
    override fun shardingKey(): String = brandToken.id

    /** Defines the bare context needed when a user takes an action that might transition for a brand. */
    data class ActionUserContext(
        /** If known, this is the user associated with the product creation source. */
        val productCreatedSourceUserToken: Token<USER>?,
        /** Current session info, null if not in a session. */
        val currentSessionData: SessionData?,
    ) {
        /**
         * Defines the session information when we update a product.
         */
        data class SessionData(
            /** The user that took this action, potentially impersonated, if known. */
            val userToken: Token<USER>?,
            /** The user impersonating if relevant */
            val impersonatorUserToken: Token<USER>?,
            /** Brand Token being edited as. */
            val editingAsBrandToken: Token<BRAND>?,
        )

        companion object {
            val NONE = ActionUserContext(null, null)
        }
    }
}
