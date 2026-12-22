package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION

internal sealed interface EntityResolutionPendingLinkDecision {
    val faireProductOptionToken: Token<PRODUCT_OPTION>

    data class Confirm(override val faireProductOptionToken: Token<PRODUCT_OPTION>) : EntityResolutionPendingLinkDecision

    data class Deny(override val faireProductOptionToken: Token<PRODUCT_OPTION>) : EntityResolutionPendingLinkDecision

    data class Edit(
        override val faireProductOptionToken: Token<PRODUCT_OPTION>,
        val editedShopifyVariantId: Long,
    ) : EntityResolutionPendingLinkDecision
}
