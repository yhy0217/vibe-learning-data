package com.faire.shop_integration.authentication.shopify.impersonation

import com.faire.api.IncorrectWriteModeException
import com.faire.core.context.WriteModeHelper
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.authentication.shopify.impersonation.audit.ShopifyImpersonationWriteAuditRecorder
import com.faire.shop_integration.authentication.shopify.impersonation.audit.ShopifyImpersonationWriteAuditRecorder.Outcome
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.writemode.WriteMode
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.ApplicationInterceptor
import misk.Chain
import kotlin.reflect.full.findAnnotation

private const val READ_ONLY_IMPERSONATION_MESSAGE = "Shopify impersonation session is read-only"

/**
 * Read-only enforcement and the per-write audit trail for the impersonated Shopify sales channel REST surface.
 *
 * Scoped by [ShopifySalesChannelAppScoping] rather than by a route prefix: `WebConstants` defines both
 * `SHOPIFY_SALES_CHANNEL_PATH` (`/integration/api/shopify`) and `SHOPIFY_RETAILER_APP_API_PATH`
 * (`/integration/api/shopify/retailer`), so a prefix match would also govern the unrelated retailer app surface.
 *
 * The gate covers only that annotated surface. `ShopifySalesChannelGraphQLAction.salesChannelGraphQL` — the one
 * impersonation-reachable route that egresses to the Shopify Admin API — is deliberately unannotated and therefore
 * ungated here; its read-only guarantee is `ShopifyGraphQLMutationGuard.requireQueryOnly`.
 */
@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class ShopifyImpersonationWriteGateInterceptor private constructor(
    private val impersonationContextHolder: ActionScopedOptional<ImpersonationContextHolder>,
    private val writeModeHelper: WriteModeHelper,
    private val writeAuditRecorder: ShopifyImpersonationWriteAuditRecorder,
    private val actionName: String,
    private val isMutatingAction: Boolean,
) : ApplicationInterceptor {
    override fun intercept(chain: Chain): Any {
        val context = impersonationContextHolder.getIfInScope()?.value
            ?: return chain.proceed(chain.args)

        if (ShopifyImpersonationWriteGate.shouldBlock(context.writeMode, isMutatingAction)) {
            throw IncorrectWriteModeException(READ_ONLY_IMPERSONATION_MESSAGE)
        }

        if (!isMutatingAction) {
            return proceedInImpersonatedWriteMode(context, chain)
        }

        writeAuditRecorder.requireIntentRecorded(context = context, actionName = actionName)

        val result = runCatching { proceedInImpersonatedWriteMode(context, chain) }
        writeAuditRecorder.recordResult(
            context = context,
            actionName = actionName,
            outcome = if (result.isSuccess) Outcome.SUCCEEDED else Outcome.FAILED,
        )
        return result.getOrThrow()
    }

    private fun proceedInImpersonatedWriteMode(context: ImpersonationContext, chain: Chain): Any {
        return if (context.writeMode == WriteMode.WRITE_MODE_RW) {
            writeModeHelper.runWithReadWriteMode { chain.proceed(chain.args) }
        } else {
            writeModeHelper.runWithReadOnlyMode { chain.proceed(chain.args) }
        }
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val impersonationContextHolder: ActionScopedOptional<ImpersonationContextHolder>,
        private val writeModeHelper: WriteModeHelper,
        private val writeAuditRecorder: ShopifyImpersonationWriteAuditRecorder,
    ) : ApplicationInterceptor.Factory {
        override fun create(action: Action): ApplicationInterceptor? {
            action.function.findAnnotation<ShopifySalesChannelAppScoping>() ?: return null

            return ShopifyImpersonationWriteGateInterceptor(
                impersonationContextHolder = impersonationContextHolder,
                writeModeHelper = writeModeHelper,
                writeAuditRecorder = writeAuditRecorder,
                // Action.name is only the class name, so the function has to be appended for the audit detail to
                // identify the endpoint when one action class exposes several mutating endpoints.
                actionName = "${action.name}.${action.function.name}",
                isMutatingAction = ShopifyImpersonationWriteGate.isMutatingFunction(action.function),
            )
        }
    }
}
