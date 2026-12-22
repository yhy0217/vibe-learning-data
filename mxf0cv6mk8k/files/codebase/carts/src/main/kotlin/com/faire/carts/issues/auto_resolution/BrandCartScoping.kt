package com.faire.carts.issues.auto_resolution

import com.faire.carts.issues.auto_resolution.BrandCartScoping.ScopeContext
import com.faire.carts.persistence.BrandCartQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.LogMetadataKeys.BRAND_CART_TOKEN
import com.faire.core.logging.LogMetadataKeys.BRAND_TOKEN
import com.faire.core.logging.LogMetadataKeys.CART_TOKEN
import com.faire.core.logging.LogMetadataKeys.RETAILER_TOKEN
import com.faire.core.logging.LoggingMdc
import com.faire.persistence.Transactor
import com.faire.syncjobs.context.TokenScopingContext
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val scopingContext = ThreadLocal<ScopeContext>()

/**
 * Scoping context for a Brand Cart
 */
@Singleton
internal class BrandCartScoping @Inject constructor(
    private val transactor: Transactor,
) : TokenScopingContext<BRAND_CART> {
    data class ScopeContext(
        val brandCartToken: Token<BRAND_CART>,
        val cartToken: Token<CART>,
        val brandToken: Token<BRAND>,
        val retailerToken: Token<RETAILER>?,
    )

    override fun <T> inTokenScopedContext(
        contextToken: Token<BRAND_CART>,
        useReplica: Boolean,
        code: () -> T,
    ): T {
        checkCanStart()
        val context = buildScopeContext(contextToken, useReplica)

        return try {
            scopingContext.set(context)
            LoggingMdc.withLoggingContext(map = populateDiagnosticContext(), restorePrevious = true, body = code)
        } finally {
            scopingContext.remove()
        }
    }

    override fun isInScope(): Boolean {
        return scopingContext.get() != null
    }

    override fun populateDiagnosticContext(): Map<String, String> {
        val context = getScopeContext()

        return mapOf(
            BRAND_CART_TOKEN to context.brandCartToken.id,
            CART_TOKEN to context.cartToken.id,
            BRAND_TOKEN to context.brandToken.id,
            RETAILER_TOKEN to (context.retailerToken?.id ?: "unknown"),
        )
    }

    private fun checkCanStart() {
        check(!isInScope()) { "Cannot start scope when there is another scope started" }
        check(!transactor.inTransaction()) { "Cannot start scope while inside a transaction" }
    }

    private fun buildScopeContext(
        brandCartToken: Token<BRAND_CART>,
        useReplica: Boolean,
    ): ScopeContext {
        val brandCart = if (useReplica) {
            transactor.callReplicaReadOnly { session ->
                BrandCartQueries.getBrandCartData(session, brandCartToken)
            }
        } else {
            transactor.callPrimaryReadOnly { session ->
                BrandCartQueries.getBrandCartData(session, brandCartToken)
            }
        } ?: throw IllegalStateException("Cannot start scope for non-existent brand cart $brandCartToken")

        return ScopeContext(
            brandCartToken = brandCartToken,
            cartToken = brandCart.cartToken,
            brandToken = brandCart.brandToken,
            retailerToken = brandCart.retailerToken,
        )
    }

    private fun getScopeContext(): ScopeContext {
        return scopingContext.get() ?: throw IllegalStateException("Not in scope")
    }
}
