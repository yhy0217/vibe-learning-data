package com.faire.shop_integration.authentication.shopify.impersonation

import com.faire.core.logging.LoggingMdc

private const val SHOPIFY_IMPERSONATION = "shopify_impersonation"
private const val SHOPIFY_IMPERSONATION_ACTOR = "shopify_impersonation_actor"
private const val SHOPIFY_IMPERSONATION_SID = "shopify_impersonation_sid"
private const val SHOPIFY_IMPERSONATION_WRITE_MODE = "shopify_impersonation_write_mode"

/**
 * The log context every impersonated request carries. Impersonated traffic must be attributable on the same keys
 * whether it authenticated through [ShopifyImpersonationCallerAuthenticator] or inline in an `@Unauthenticated`
 * action, because Datadog queries and the audit stream join on them.
 */
internal object ShopifyImpersonationLogContext {
    fun stampImpersonationLogContext(context: ImpersonationContext) {
        LoggingMdc.patchLoggingContext(
            mapOf(
                SHOPIFY_IMPERSONATION to true.toString(),
                SHOPIFY_IMPERSONATION_ACTOR to context.actor.id,
                SHOPIFY_IMPERSONATION_SID to context.sid,
                SHOPIFY_IMPERSONATION_WRITE_MODE to context.writeMode.name,
            ),
        )
    }
}
