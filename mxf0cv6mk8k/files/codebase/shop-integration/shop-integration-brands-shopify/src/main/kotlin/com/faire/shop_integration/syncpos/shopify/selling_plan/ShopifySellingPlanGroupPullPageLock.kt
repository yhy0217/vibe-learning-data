package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK

internal object ShopifySellingPlanGroupPullPageLock {
    fun newGroupsLockName(posLinkToken: Token<RETAILER_POS_LINK>): String =
        "shopify-selling-plan-group-pull-new::${posLinkToken.id}"

    fun existingGroupsLockName(posLinkToken: Token<RETAILER_POS_LINK>): String =
        "shopify-selling-plan-group-pull-existing::${posLinkToken.id}"
}
