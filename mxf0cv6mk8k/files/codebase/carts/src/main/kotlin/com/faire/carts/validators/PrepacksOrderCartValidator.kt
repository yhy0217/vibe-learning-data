package com.faire.carts.validators

import com.faire.carts.CartClient.CartValidationResult
import com.faire.carts.OrderCartValidationParams
import com.faire.carts.OrderCartValidator
import com.faire.carts.PrePackCartRuleChecker
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea.CART
import com.faire.localization.MoneyFormatter
import com.faire.proto.data.Order.FailureReason.PRE_PACK_CONSTRAINTS_VIOLATED
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(CART)

/**
 * This validator checks if the cart contains any prepacks and if so, validates the cart against the prepack constraints
 */
@Singleton
internal class PrepacksOrderCartValidator @Inject internal constructor(
    private val prePackCartRuleChecker: PrePackCartRuleChecker,
    private val moneyFormatter: MoneyFormatter,
) : OrderCartValidator {
    override fun validateCartItemsForOrder(validationParams: OrderCartValidationParams): CartValidationResult? {
        // prepack validations are skipped for brand invoices
        if (validationParams.isForBrandInvoice) return null

        val brandTokens = mutableSetOf<Token<BRAND>>()

        prePackCartRuleChecker.findAndActionStalePrePackCartItems(
            validationParams.retailer?.country,
            validationParams.cartItems,
            cartItemMissingCollectionTokenConsumer = { dbCartItem ->
                brandTokens.add(dbCartItem.brandToken)
                logger.info("Option should be part of a prepack ${dbCartItem.productOption.token}")
            },
            cartItemDeactivatedPrePackCartConsumer = { _, dbCartItem ->
                brandTokens.add(dbCartItem.brandToken)
                logger.info("Prepack has been deactivated ${dbCartItem.productCollectionToken}")
            },
            prePackItemsMissingFromCartConsumer = { prePack, prePackCartItems, missingOptions ->
                brandTokens.add(prePackCartItems.first().brandToken)
                logger.info("Some options in the prepack ${prePack.token} were missing from the cart: $missingOptions")
            },
            cartItemIsNoLongerInPrePackConsumer = { prePack, dbCartItem ->
                brandTokens.add(dbCartItem.brandToken)
                logger.info(
                    "A cart item was found on prepack ${prePack.token} that is no longer an " +
                        "option on the pack: ${dbCartItem.token} / ${dbCartItem.productOption.token}",
                )
            },
            cartItemHasInvalidQuantity = { prePack, _, dbCartItem, cartQuantity, expectedQuantity ->
                brandTokens.add(prePack.brandToken!!)
                logger.info(
                    "Cart item ${dbCartItem.token} / ${dbCartItem.productOption.token} for prepack ${prePack.token}" +
                        " has an incorrect quantity according to the prepack ratio;" +
                        " current quantity: $cartQuantity; should be $expectedQuantity.",
                )
            },
            prePackHasInsufficientStock = { _, _ -> },
            prePackHasStalePrice = { prePack, _, _, oldPrice, newPrice ->
                brandTokens.add(prePack.brandToken!!)
                logger.info(
                    "Some items in the prepack ${prePack.token} have stale prices;" +
                        " current total price in cents: ${moneyFormatter.format(oldPrice)};" +
                        " should be ${moneyFormatter.format(newPrice)}.",
                )
            },
        )
        return when {
            brandTokens.isNotEmpty() -> CartValidationResult(
                PRE_PACK_CONSTRAINTS_VIOLATED,
                brandTokens,
            )
            else -> null
        }
    }
}
