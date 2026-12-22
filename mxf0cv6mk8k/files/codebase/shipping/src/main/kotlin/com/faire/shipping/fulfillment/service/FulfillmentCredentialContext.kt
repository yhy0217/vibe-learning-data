package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.isValidTokenOf

enum class FaireAccount {
    SHIPBOB,
}

sealed class FulfillmentCredentialContext {
    data class BrandAccount(
        val brandToken: Token<BRAND>,
    ) : FulfillmentCredentialContext()

    data class ParentAccount(
        val account: FaireAccount,
    ) : FulfillmentCredentialContext()
}

internal object FulfillmentRequestSourceResolver {
    fun isBatchedFulfillmentOrder(
        sourceOrderReferenceId: String?,
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
    ): Boolean = sourceOrderReferenceId == fulfillmentOrderToken.id

    fun isFulfillmentOrderReference(sourceOrderReferenceId: String?): Boolean =
        sourceOrderReferenceId.isValidTokenOf(FULFILLMENT_ORDER)

    fun isBrandOrderReference(sourceOrderReferenceId: String?): Boolean =
        sourceOrderReferenceId.isValidTokenOf(BRAND_ORDER)
}
