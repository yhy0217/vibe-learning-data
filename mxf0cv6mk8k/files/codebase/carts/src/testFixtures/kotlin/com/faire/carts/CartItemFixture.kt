package com.faire.carts

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.money.moneyOf
import com.faire.proto.data.CartItem
import com.faire.proto.data.FaireMoney
import org.joda.money.CurrencyUnit

internal object CartItemFixture {
    fun create(
        token: Token<CART_ITEM> = Token.generate(),
        brandToken: Token<BRAND> = Token.generate(),
        productToken: Token<PRODUCT> = Token.generate(),
        productOptionToken: Token<PRODUCT_OPTION> = Token.generate(),
        productCollectionToken: Token<PREPACK>? = null,
        quantity: Long = 2L,
        price: FaireMoney = moneyOf(25_00L, CurrencyUnit.USD),
        retailPrice: FaireMoney = moneyOf(50_00L, CurrencyUnit.USD),
        totalPrice: FaireMoney = moneyOf(50_00L, CurrencyUnit.USD),
        testerPrice: FaireMoney? = moneyOf(5_00L, CurrencyUnit.USD),
        includesTester: Boolean = true,
        addedToCartAt: Long = 1700000000000L,
        checkedOutAt: Long? = null,
        preordered: Boolean = false,
        expectedShipDate: Long? = null,
        expectedShipWindowDays: Long? = null,
        allowSalesWhenOutOfStock: Boolean = false,
        estimatedDutiesAndTaxesCents: Long? = null,
        isHighlightedProductFromPromotionalEvent: Boolean = false,
        createdAt: Long = 1700000000000L,
        updatedAt: Long = 1700000000000L,
        groupName: String? = null,
    ): CartItem {
        return CartItem(
            token = token.id,
            brandToken = brandToken.id,
            productToken = productToken.id,
            productOptionToken = productOptionToken.id,
            productCollectionToken = productCollectionToken?.id,
            quantity = quantity,
            price = price,
            retailPrice = retailPrice,
            totalPrice = totalPrice,
            testerPrice = testerPrice,
            includesTester = includesTester,
            addedToCartAt = addedToCartAt,
            checkedOutAt = checkedOutAt,
            customizations = listOf(),
            estimatedDutiesAndTaxesCents = estimatedDutiesAndTaxesCents,
            dutiesAndTaxesEstimates = listOf(),
            preordered = preordered,
            expectedShipDate = expectedShipDate,
            expectedShipWindowDays = expectedShipWindowDays,
            allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
            cartItemIssues = listOf(),
            isHighlightedProductFromPromotionalEvent = isHighlightedProductFromPromotionalEvent,
            settingsToAssignOnView = listOf(),
            createdAt = createdAt,
            updatedAt = updatedAt,
            groupName = groupName,
        )
    }
}
