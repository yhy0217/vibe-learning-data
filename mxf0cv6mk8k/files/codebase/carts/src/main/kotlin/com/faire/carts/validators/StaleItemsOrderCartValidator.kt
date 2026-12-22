package com.faire.carts.validators

import com.faire.carts.CartClient.CartValidationResult
import com.faire.carts.CartSetting.ENABLE_CART_UPDATE_PRODUCER_GRAPH_XP_261124
import com.faire.carts.CartSetting.SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123
import com.faire.carts.CartSetting.SKIP_AUTO_RESOLUTION_ON_CART_FETCHES_XP_261211
import com.faire.carts.OrderCartValidationParams
import com.faire.carts.OrderCartValidator
import com.faire.carts.issues.CartItemIssuesService
import com.faire.carts.metrics.OrderPlacementBlockedByCartItemIssuesMetric
import com.faire.carts.metrics.OrderPlacementBlockedByCartItemIssuesMetric.ExperimentBucket
import com.faire.carts.metrics.OrderPlacementBlockedByCartItemIssuesMetric.ExperimentBucket.CONTROL
import com.faire.carts.metrics.OrderPlacementBlockedByCartItemIssuesMetric.ExperimentBucket.NOT_IN_EXPERIMENT
import com.faire.carts.metrics.OrderPlacementBlockedByCartItemIssuesMetric.ExperimentBucket.TREATMENT
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Order.FailureReason.CART_CONTAINS_STALE_ITEMS
import com.faire.settings.Settings
import com.faire.settings.definitions.ExperimentSetting
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class StaleItemsOrderCartValidator @Inject internal constructor(
    private val cartItemIssuesService: CartItemIssuesService,
    private val settings: Settings,
) : OrderCartValidator {
    private val logger = Logger.getLogger(ProductArea.CART)

    override fun validateCartItemsForOrder(validationParams: OrderCartValidationParams): CartValidationResult? {
        if (validationParams.isForBrandInvoice || validationParams.isForPurchaseOrder) return null

        val cartItemIssuesCreated = cartItemIssuesService.forceRefreshIssuesForOrder(validationParams.cartItems)
        val cartItemTokensWithIssues = cartItemIssuesCreated.map { it.cartItemToken!!.toToken<CART_ITEM>() }
        val cartItemsByToken = validationParams.cartItems
            .associateBy { if (it.isPrePack) it.productCollectionToken else it.token }

        val failedBrandTokens = cartItemTokensWithIssues.mapToSet { cartItemsByToken.getValue(it).brandToken }

        return if (failedBrandTokens.isEmpty()) {
            null
        } else {
            val issueDetails = cartItemIssuesCreated.map { issue ->
                val cartItem = cartItemsByToken.getValue(issue.cartItemToken!!.toToken<CART_ITEM>())
                mapOf(
                    "cartItemToken" to cartItem.token.id,
                    "reason" to issue.reason?.name,
                    "brandToken" to cartItem.brandToken.id,
                    "productOptionToken" to cartItem.productOption.token.id,
                    "isPrePack" to cartItem.isPrePack,
                    "quantity" to cartItem.quantity,
                    "availableUnits" to cartItem.productOption.availableUnits,
                    "isSalesPaused" to cartItem.productOption.isSalesPaused,
                )
            }
            logger.info(
                "Order validation found stale cart items",
                mapOf(LogMetadataKeys.CART_TOKEN to validationParams.cartItems.first().cartToken.id) +
                    CustomLogDetails.metadata(
                        "failedBrandTokens" to failedBrandTokens.map { it.id },
                        "issues" to issueDetails,
                    ),
            )
            recordBlockedOrderPlacement(validationParams)
            CartValidationResult(
                failureReason = CART_CONTAINS_STALE_ITEMS,
                failedBrandTokens = failedBrandTokens,
                failureMessageKey = StaleCartItemsOrderFailureMessageResolver.messageKey(cartItemIssuesCreated),
            )
        }
    }

    private fun recordBlockedOrderPlacement(validationParams: OrderCartValidationParams) {
        val retailerToken = validationParams.retailer?.token
        if (retailerToken == null) {
            OrderPlacementBlockedByCartItemIssuesMetric.record(NOT_IN_EXPERIMENT, NOT_IN_EXPERIMENT, NOT_IN_EXPERIMENT)
            return
        }

        val skipRefetchAutoResolutionBucket =
            experimentBucket(retailerToken, SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123)
        val producerGraphBucket = if (settings.get(retailerToken, SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123)) {
            experimentBucket(retailerToken, ENABLE_CART_UPDATE_PRODUCER_GRAPH_XP_261124)
        } else {
            NOT_IN_EXPERIMENT
        }
        OrderPlacementBlockedByCartItemIssuesMetric.record(
            skipRefetchAutoResolutionBucket = skipRefetchAutoResolutionBucket,
            producerGraphBucket = producerGraphBucket,
            skipFetchAutoResolutionBucket = experimentBucket(retailerToken, SKIP_AUTO_RESOLUTION_ON_CART_FETCHES_XP_261211),
        )
    }

    private fun experimentBucket(
        retailerToken: Token<RETAILER>,
        setting: ExperimentSetting<Boolean, Token<RETAILER>>,
    ): ExperimentBucket {
        if (!settings.selectBucket(setting, retailerToken).isExperimentBucket()) return NOT_IN_EXPERIMENT
        return if (settings.get(retailerToken, setting)) TREATMENT else CONTROL
    }
}
