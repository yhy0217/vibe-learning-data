package com.faire.shop_integration.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.syncjobs.context.TokenScopingContext
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
@Singleton
internal class BrandScoping @Inject internal constructor(
    private val brandLinkScoping: BrandLinkScoping,
) : TokenScopingContext<BRAND> {
    override fun <T> inTokenScopedContext(contextToken: Token<BRAND>, useReplica: Boolean, code: () -> T): T {
        return brandLinkScoping.inFaireBrandScope(contextToken, useReplica, code)
    }

    override fun isInScope(): Boolean {
        return brandLinkScoping.isInScope()
    }

    override fun populateDiagnosticContext(): Map<String, String> {
        return brandLinkScoping.populateDiagnosticContext()
    }
}
