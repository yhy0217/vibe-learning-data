package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.api.ApiException.Companion.badRequest
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toTokenOrNull
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.UpdateEntityResolutionPendingLinksRequest
import com.faire.shop_integration.UpdateEntityResolutionPendingLinksRequest.DecisionType
import com.faire.shop_integration.faire.brand.entity_resolution.EntityResolutionPendingLinkDecision.Confirm
import com.faire.shop_integration.faire.brand.entity_resolution.EntityResolutionPendingLinkDecision.Deny
import com.faire.shop_integration.faire.brand.entity_resolution.EntityResolutionPendingLinkDecision.Edit

@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal object UpdateEntityResolutionPendingLinksRequestValidator {
    const val MAX_PENDING_LINK_DECISIONS = 500

    fun toDecisions(request: UpdateEntityResolutionPendingLinksRequest): List<EntityResolutionPendingLinkDecision> {
        if (request.decisions.isEmpty()) {
            throw badRequest("decisions must not be empty")
        }
        if (request.decisions.size > MAX_PENDING_LINK_DECISIONS) {
            throw badRequest("decisions must not have more than $MAX_PENDING_LINK_DECISIONS entries")
        }

        val decisions = request.decisions.map { toDecision(it) }

        val duplicateTokens = decisions.duplicatesOf { it.faireProductOptionToken }
        if (duplicateTokens.isNotEmpty()) {
            throw badRequest("Each pending link takes one decision, but got several for $duplicateTokens")
        }
        val duplicateEditedVariantIds = decisions.filterIsInstance<Edit>().duplicatesOf { it.editedShopifyVariantId }
        if (duplicateEditedVariantIds.isNotEmpty()) {
            throw badRequest("Several EDIT decisions picked the same Shopify variant: $duplicateEditedVariantIds")
        }
        return decisions
    }

    private fun toDecision(decision: UpdateEntityResolutionPendingLinksRequest.Decision): EntityResolutionPendingLinkDecision {
        val faireProductOptionToken = decision.faireProductOptionToken?.toTokenOrNull<PRODUCT_OPTION>()
            ?: throw badRequest("faireProductOptionToken must be a product option token")
        val decisionType = decision.decisionType
        if (decisionType != DecisionType.EDIT && decision.editedShopifyVariantId != null) {
            throw badRequest("editedShopifyVariantId is only allowed on EDIT [token=$faireProductOptionToken]")
        }
        return when (decisionType) {
            DecisionType.CONFIRM -> Confirm(faireProductOptionToken)
            DecisionType.DENY -> Deny(faireProductOptionToken)
            DecisionType.EDIT -> Edit(
                faireProductOptionToken = faireProductOptionToken,
                editedShopifyVariantId = decision.editedShopifyVariantId
                    ?: throw badRequest("EDIT needs an editedShopifyVariantId [token=$faireProductOptionToken]"),
            )
            DecisionType.DECISION_TYPE_UNKNOWN, null ->
                throw badRequest("decisionType must be CONFIRM, DENY or EDIT [token=$faireProductOptionToken]")
        }
    }

    private fun <T, K> List<T>.duplicatesOf(key: (T) -> K): Set<K> {
        return groupingBy(key).eachCount().filterValues { it > 1 }.keys
    }
}
