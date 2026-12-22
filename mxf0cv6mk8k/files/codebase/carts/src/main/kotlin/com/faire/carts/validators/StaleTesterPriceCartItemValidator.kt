package com.faire.carts.validators

import com.faire.carts.issues.CartItemIssueBuilder
import com.faire.carts.pricing.CartProductTesterPriceProvider
import com.faire.money.MoneyChanger
import com.faire.proto.data.CartItemIssue
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class StaleTesterPriceCartItemValidator @Inject internal constructor(
    private val testerPriceProvider: CartProductTesterPriceProvider,
    moneyChanger: MoneyChanger,
    cartItemIssueBuilder: CartItemIssueBuilder,
) : CartItemValidator, BaseStaleTesterPriceCartItemValidator(moneyChanger, cartItemIssueBuilder) {
    override fun match(cartItem: CartItemForValidation, retailer: RetailerForValidation?): Boolean {
        return match(
            cartItem = cartItem.toCartItemForPriceValidation(),
            productTesterPrice = testerPriceProvider.get(
                brandToken = cartItem.brandToken,
                testerPrices = cartItem.product.testerPrices,
                retailerCountry = retailer?.country,
            ),
            retailerCurrency = retailer?.currency,
        )
    }

    override fun createIssue(cartItem: CartItemForValidation, retailer: RetailerForValidation?): CartItemIssue {
        return createIssue(
            cartItem = cartItem.toCartItemForPriceValidation(),
            productTesterPrice = testerPriceProvider.get(
                brandToken = cartItem.brandToken,
                testerPrices = cartItem.product.testerPrices,
                retailerCountry = retailer?.country,
            ),
            retailerCurrency = retailer?.currency,
        )
    }

    private fun CartItemForValidation.toCartItemForPriceValidation(): CartItemForPriceValidation {
        return CartItemForPriceValidation(
            token = token,
            includesTester = includesTester,
            testerPriceCents = testerPriceCents,
        )
    }
}
