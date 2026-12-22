package com.faire.carts.validators

import com.faire.carts.issues.CartItemIssueBuilder
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class DeactivatedItemCartItemValidator @Inject internal constructor(
    private val cartItemIssueBuilder: CartItemIssueBuilder,
) : CartItemValidator {
    override fun match(cartItem: CartItemForValidation, retailer: RetailerForValidation?): Boolean {
        // Display cart items are validated in [FreeDisplayCartItemsBulkValidator]
        if (cartItem.product.merchandisingType == Product.MerchandisingType.DISPLAY) return false

        // Custom products are created in SOFT_DELETED state but should still be considered valid for purchase
        // in brand invoices. Only validate that the brand is active for custom products.
        if (cartItem.product.merchandisingType == Product.MerchandisingType.CUSTOM) {
            return !cartItem.brandIsActive
        }

        // excluding SALES_PAUSED items from deactivated items as it is handled by OutOfStockCartItemValidator
        return !cartItem.brandIsActive
            || (!cartItem.product.isForSale && !cartItem.product.isSalesPaused)
            || (!cartItem.productOption.isForSale && !cartItem.productOption.isSalesPaused)
    }

    override fun createIssue(cartItem: CartItemForValidation, retailer: RetailerForValidation?): CartItemIssue {
        return cartItemIssueBuilder.productDeactivated()
    }
}
