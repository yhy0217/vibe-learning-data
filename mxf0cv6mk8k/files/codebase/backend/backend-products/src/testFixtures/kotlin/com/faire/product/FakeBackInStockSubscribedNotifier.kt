package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.test.ResettableFake
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class FakeBackInStockSubscribedNotifier @Inject constructor(
    private val backInStockSubscribedBrazeEventSender: BackInStockSubscribedBrazeEventSender,
) : BackInStockSubscribedNotifier, ResettableFake {
    var notifyFailure: Exception? = null

    override fun notifySubscribed(
        userToken: Token<USER>,
        retailerToken: Token<RETAILER>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>?,
    ) {
        val failure = notifyFailure
        if (failure != null) {
            throw failure
        }
        backInStockSubscribedBrazeEventSender.notifySubscribed(
            userToken = userToken,
            retailerToken = retailerToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
        )
    }

    override fun reset() {
        notifyFailure = null
    }
}
