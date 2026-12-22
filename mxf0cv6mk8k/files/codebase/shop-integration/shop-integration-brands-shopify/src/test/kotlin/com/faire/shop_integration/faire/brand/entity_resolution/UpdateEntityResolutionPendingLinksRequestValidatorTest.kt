package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.UpdateEntityResolutionPendingLinksRequest
import com.faire.shop_integration.UpdateEntityResolutionPendingLinksRequest.Decision
import com.faire.shop_integration.UpdateEntityResolutionPendingLinksRequest.DecisionType
import com.faire.shop_integration.faire.brand.entity_resolution.EntityResolutionPendingLinkDecision.Confirm
import com.faire.shop_integration.faire.brand.entity_resolution.EntityResolutionPendingLinkDecision.Deny
import com.faire.shop_integration.faire.brand.entity_resolution.EntityResolutionPendingLinkDecision.Edit
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private val FIRST_OPTION_TOKEN = Token.generate<PRODUCT_OPTION>()
private val SECOND_OPTION_TOKEN = Token.generate<PRODUCT_OPTION>()
private val THIRD_OPTION_TOKEN = Token.generate<PRODUCT_OPTION>()
private const val EDITED_SHOPIFY_VARIANT_ID = 1001L

@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class UpdateEntityResolutionPendingLinksRequestValidatorTest {
    @Test
    fun `turns each decision into its typed decision`() {
        val decisions = toDecisions(
            decision(FIRST_OPTION_TOKEN, DecisionType.CONFIRM),
            decision(SECOND_OPTION_TOKEN, DecisionType.DENY),
            decision(THIRD_OPTION_TOKEN, DecisionType.EDIT, EDITED_SHOPIFY_VARIANT_ID),
        )

        assertThat(decisions).containsExactly(
            Confirm(FIRST_OPTION_TOKEN),
            Deny(SECOND_OPTION_TOKEN),
            Edit(THIRD_OPTION_TOKEN, EDITED_SHOPIFY_VARIANT_ID),
        )
    }

    @Test
    fun `rejects an empty request`() {
        assertThatThrownBy { toDecisions() }.isBadRequest("decisions must not be empty")
    }

    @Test
    fun `rejects more decisions than the cap`() {
        val decisions = denyDecisions(UpdateEntityResolutionPendingLinksRequestValidator.MAX_PENDING_LINK_DECISIONS + 1)

        assertThatThrownBy { toDecisions(*decisions) }
            .isBadRequest("decisions must not have more than 500 entries")
    }

    @Test
    fun `accepts as many decisions as the cap`() {
        val decisions = denyDecisions(UpdateEntityResolutionPendingLinksRequestValidator.MAX_PENDING_LINK_DECISIONS)

        assertThat(toDecisions(*decisions)).hasSize(UpdateEntityResolutionPendingLinksRequestValidator.MAX_PENDING_LINK_DECISIONS)
    }

    @Test
    fun `rejects a decision without a token`() {
        assertThatThrownBy { toDecisions(Decision(decisionType = DecisionType.CONFIRM)) }
            .isBadRequest("faireProductOptionToken must be a product option token")
    }

    @Test
    fun `rejects a decision whose token is not a product option token`() {
        assertThatThrownBy { toDecisions(Decision(faireProductOptionToken = "p_product", decisionType = DecisionType.CONFIRM)) }
            .isBadRequest("faireProductOptionToken must be a product option token")
    }

    @Test
    fun `rejects an unknown decision type`() {
        assertThatThrownBy { toDecisions(decision(FIRST_OPTION_TOKEN, DecisionType.DECISION_TYPE_UNKNOWN)) }
            .isBadRequest("decisionType must be CONFIRM, DENY or EDIT [token=$FIRST_OPTION_TOKEN]")
    }

    @Test
    fun `rejects a decision without a decision type`() {
        assertThatThrownBy { toDecisions(Decision(faireProductOptionToken = FIRST_OPTION_TOKEN.id)) }
            .isBadRequest("decisionType must be CONFIRM, DENY or EDIT [token=$FIRST_OPTION_TOKEN]")
    }

    @Test
    fun `rejects an edit without an edited variant`() {
        assertThatThrownBy { toDecisions(decision(FIRST_OPTION_TOKEN, DecisionType.EDIT)) }
            .isBadRequest(
                "EDIT needs an editedShopifyVariantId [token=$FIRST_OPTION_TOKEN]",
            )
    }

    @Test
    fun `rejects a confirm with an edited variant`() {
        assertThatThrownBy { toDecisions(decision(FIRST_OPTION_TOKEN, DecisionType.CONFIRM, EDITED_SHOPIFY_VARIANT_ID)) }
            .isBadRequest("editedShopifyVariantId is only allowed on EDIT [token=$FIRST_OPTION_TOKEN]")
    }

    @Test
    fun `rejects a deny with an edited variant`() {
        assertThatThrownBy { toDecisions(decision(FIRST_OPTION_TOKEN, DecisionType.DENY, EDITED_SHOPIFY_VARIANT_ID)) }
            .isBadRequest("editedShopifyVariantId is only allowed on EDIT [token=$FIRST_OPTION_TOKEN]")
    }

    @Test
    fun `rejects two decisions for the same pending link`() {
        assertThatThrownBy {
            toDecisions(
                decision(FIRST_OPTION_TOKEN, DecisionType.CONFIRM),
                decision(FIRST_OPTION_TOKEN, DecisionType.DENY),
            )
        }.isBadRequest("Each pending link takes one decision, but got several for [$FIRST_OPTION_TOKEN]")
    }

    @Test
    fun `rejects two edits that pick the same variant`() {
        assertThatThrownBy {
            toDecisions(
                decision(FIRST_OPTION_TOKEN, DecisionType.EDIT, EDITED_SHOPIFY_VARIANT_ID),
                decision(SECOND_OPTION_TOKEN, DecisionType.EDIT, EDITED_SHOPIFY_VARIANT_ID),
            )
        }.isBadRequest("Several EDIT decisions picked the same Shopify variant: [$EDITED_SHOPIFY_VARIANT_ID]")
    }

    private fun toDecisions(vararg decisions: Decision): List<EntityResolutionPendingLinkDecision> {
        return UpdateEntityResolutionPendingLinksRequestValidator.toDecisions(
            UpdateEntityResolutionPendingLinksRequest(decisions = decisions.toList()),
        )
    }

    private fun denyDecisions(count: Int): Array<Decision> {
        return Array(count) { decision(Token.generate(), DecisionType.DENY) }
    }

    private fun decision(
        faireProductOptionToken: Token<PRODUCT_OPTION>,
        decisionType: DecisionType,
        editedShopifyVariantId: Long? = null,
    ): Decision {
        return Decision(
            faireProductOptionToken = faireProductOptionToken.id,
            decisionType = decisionType,
            editedShopifyVariantId = editedShopifyVariantId,
        )
    }
}
