package com.faire.carts.validators

import com.faire.carts.issues.CartItemIssueBuilder
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.money.moneyOf
import com.faire.money.MoneyChanger
import com.faire.proto.data.CartItem
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.CartItemWithoutProductFields
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import kotlin.math.absoluteValue

// changes in 2 cents or less are not enough to bother the retailer with an issue
// also, this prevents money conversion fluctuations (like FD-50743)
// note: these are cents on the cart's currency
private const val DIFFERENCE_THRESHOLD = 2L

@Singleton
internal open class BaseStaleTesterPriceCartItemValidator @Inject constructor(
    private val moneyChanger: MoneyChanger,
    private val cartItemIssueBuilder: CartItemIssueBuilder,
) {
    fun match(
        cartItem: CartItemWithoutProductFields,
        productTesterPrice: FaireMoney?,
        retailerCurrency: CurrencyUnit?,
    ): Boolean {
        return match(
            cartItem = cartItem.cartItem!!.toCartItemForPriceValidation(),
            productTesterPrice = productTesterPrice,
            retailerCurrency = retailerCurrency,
        )
    }

    fun match(
        cartItem: CartItemForPriceValidation,
        productTesterPrice: FaireMoney?,
        retailerCurrency: CurrencyUnit?,
    ): Boolean {
        if (!cartItem.includesTester) return false
        if (productTesterPrice == null) return false

        val currency = retailerCurrency ?: CurrencyUnit.USD
        val cartPrice = cartItem.testerPriceCents ?: 0 // this value is in [currency]

        val currentPrice = moneyChanger.convert(productTesterPrice, currency).amountCents ?: 0

        // note: we wanna do the diff in the retailer's currency so that the THRESHOLD represent cents in the
        // retailer currency and not USD
        val diff = (cartPrice - currentPrice).absoluteValue
        return diff > DIFFERENCE_THRESHOLD
    }

    fun createIssue(
        cartItem: CartItemWithoutProductFields,
        productTesterPrice: FaireMoney?,
        retailerCurrency: CurrencyUnit?,
    ): CartItemIssue {
        return createIssue(
            cartItem = cartItem.cartItem!!.toCartItemForPriceValidation(),
            productTesterPrice = productTesterPrice,
            retailerCurrency = retailerCurrency,
        )
    }

    fun createIssue(
        cartItem: CartItemForPriceValidation,
        productTesterPrice: FaireMoney?,
        retailerCurrency: CurrencyUnit?,
    ): CartItemIssue {
        val currency = retailerCurrency ?: CurrencyUnit.USD
        val cartPrice = moneyOf(cartItem.testerPriceCents ?: 0, currency)
        val currentPrice = productTesterPrice?.let { moneyChanger.convert(it, currency) } ?: moneyOf(0, currency)

        return cartItemIssueBuilder.testerWithStalePrice(cartItem.token, cartPrice, currentPrice)
    }
}

internal data class CartItemForPriceValidation(
    val token: Token<CART_ITEM>,
    val includesTester: Boolean,
    val testerPriceCents: Long?,
)

internal fun CartItem.toCartItemForPriceValidation(): CartItemForPriceValidation {
    return CartItemForPriceValidation(
        token = token?.toToken()!!,
        includesTester = includesTester ?: false,
        testerPriceCents = testerPriceCents,
    )
}
