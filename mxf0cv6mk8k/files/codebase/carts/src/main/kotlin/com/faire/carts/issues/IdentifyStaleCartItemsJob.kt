package com.faire.carts.issues

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CUSTOMER
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.MqJob

internal data class IdentifyStaleCartItemsJob(
    val productToken: Token<PRODUCT>? = null,
    val productOptionToken: Token<PRODUCT_OPTION>? = null,
    val productCollectionToken: Token<PREPACK>? = null,
    val brandToken: Token<BRAND>? = null,
    val cartToken: Token<CART>? = null,
    // for CRM changes
    val brandCustomerToken: Token<BRAND_CUSTOMER>? = null,
    // for inventory changes in carts service
    val ignoreStalenessCheck: Boolean = false,
    val triggerSource: CartItemIssueTriggerSource = CartItemIssueTriggerSource.OTHER,
    val priceChange: CartItemIssuePriceChange? = null,
    val inventoryChange: CartItemIssueInventoryChange? = null,
    val triggerSourceCounts: Map<CartItemIssueTriggerSource, Int> = mapOf(),
) : MqJob {
    fun sourceCounts(): Map<CartItemIssueTriggerSource, Int> {
        return triggerSourceCounts.ifEmpty {
            val source = if (ignoreStalenessCheck && triggerSource == CartItemIssueTriggerSource.OTHER) {
                CartItemIssueTriggerSource.INVENTORY
            } else {
                triggerSource
            }
            mapOf(source to 1)
        }
    }

    fun attribution(scope: CartItemIssueLookupScope): List<CartItemIssueAttribution> {
        val sourceCounts = sourceCounts()
        val total = sourceCounts.values.sum().toDouble()
        return sourceCounts.map { (source, count) ->
            CartItemIssueAttribution(CartItemIssueOrigin(source, scope), count / total)
        }
    }
}
